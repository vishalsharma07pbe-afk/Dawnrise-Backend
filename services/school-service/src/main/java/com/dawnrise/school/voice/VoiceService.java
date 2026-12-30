package com.dawnrise.school.voice;

import com.dawnrise.school.voice.VoiceModels.Act;
import com.dawnrise.school.voice.VoiceModels.Item;
import com.dawnrise.school.voice.VoiceModels.Kind;
import com.dawnrise.school.voice.VoiceModels.Sentence;
import com.dawnrise.school.voice.VoiceModels.Step;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;

/**
 * Turns one spoken sentence into one step on the screen. It reads no school record and changes nothing: the app carries
 * the step out as the signed-in person, so every permission check stays where it was. No sentence is stored or logged.
 */
@Service
public class VoiceService {
    private static final Logger log = LoggerFactory.getLogger(VoiceService.class);
    private static final Map<Act, Set<Kind>> TARGETS = Map.of(
            Act.TASK, Set.of(Kind.TASK), Act.OPEN, Set.of(Kind.PAGE, Kind.TAB),
            Act.PRESS, Set.of(Kind.BUTTON), Act.FILL, Set.of(Kind.FIELD),
            Act.READ, Set.of(Kind.SECTION, Kind.ROW));

    private final VoiceProperties properties;
    private final VoiceModelClient model;
    private final ObjectMapper json;
    private final Clock clock;
    private final Semaphore places;
    private final Map<Long, Window> windows = new ConcurrentHashMap<>();

    private record Window(long minute, int used) {
    }

    @org.springframework.beans.factory.annotation.Autowired
    public VoiceService(VoiceProperties properties, VoiceModelClient model, ObjectMapper json) {
        this(properties, model, json, Clock.systemUTC());
    }

    VoiceService(VoiceProperties properties, VoiceModelClient model, ObjectMapper json, Clock clock) {
        this.properties = properties;
        this.model = model;
        this.json = json;
        this.clock = clock;
        this.places = new Semaphore(properties.getConcurrentRequests());
    }

    /** Empty when the model is not set up, busy or not answering; the app then keeps to the words it knows itself. */
    public Optional<Step> understand(long userId, List<String> roles, Sentence sentence) {
        if (!properties.hasModel()) {
            return Optional.empty();
        }
        if (!allow(userId)) {
            throw new TooManySentencesException();
        }
        if (!places.tryAcquire()) {
            return Optional.empty();
        }
        try {
            return Optional.of(check(json.readTree(model.ask(VoicePrompt.system(roles), VoicePrompt.user(sentence),
                    form(sentence))), sentence));
        } catch (RestClientException | JacksonException exception) {
            // The kind of failure only: the message could repeat what was said.
            log.warn("The voice model did not answer: {}", exception.getClass().getSimpleName());
            return Optional.empty();
        } finally {
            places.release();
        }
    }

    private boolean allow(long userId) {
        long minute = clock.millis() / 60_000;
        windows.values().removeIf(window -> window.minute() < minute);
        return windows.merge(userId, new Window(minute, 1),
                (now, one) -> new Window(minute, now.used() + 1)).used() <= properties.getRequestsPerMinute();
    }

    /** The model can only write an act from the list and a name that is on the screen. */
    static Map<String, Object> form(Sentence sentence) {
        List<String> names = java.util.stream.Stream.concat(java.util.stream.Stream.of(""),
                sentence.items().stream().map(item -> VoicePrompt.plain(item.name()))).distinct().toList();
        return Map.of("type", "object", "required", List.of("act", "name", "value"), "properties", new java.util.TreeMap<>(Map.of(
                "act", Map.of("type", "string", "enum", Arrays.stream(Act.values()).map(Enum::name).toList()),
                "name", Map.of("type", "string", "enum", names),
                "value", Map.of("type", "string"))));
    }

    /** Nothing the model writes is trusted: a step that does not fit the screen or the person's own words is dropped. */
    static Step check(JsonNode answer, Sentence sentence) {
        Act act;
        try {
            act = Act.valueOf(answer.path("act").asString(""));
        } catch (IllegalArgumentException exception) {
            return Step.UNCLEAR;
        }
        String value = VoicePrompt.plain(answer.path("value").asString(""));
        if (act == Act.SCROLL) {
            String way = value.toLowerCase(Locale.ROOT);
            return Set.of("up", "down", "top", "bottom").contains(way) ? new Step(act, null, "", way) : Step.UNCLEAR;
        }
        Set<Kind> kinds = TARGETS.get(act);
        if (kinds == null) {
            return Step.of(act);
        }
        String name = answer.path("name").asString("");
        Item item = sentence.items().stream()
                .filter(one -> !name.isEmpty() && VoicePrompt.plain(one.name()).equals(name))
                .min(java.util.Comparator.comparing(one -> kinds.contains(one.kind()) ? 0 : 1)).orElse(null);
        if (item == null) {
            return Step.UNCLEAR;
        }
        // A page picked as a task, or a tab as a button, still names one thing: the app opens or presses it its own way.
        if (!kinds.contains(item.kind())) {
            act = switch (item.kind()) {
                case TASK -> Act.TASK;
                case PAGE, TAB -> Act.OPEN;
                case SECTION, ROW -> Act.READ;
                case BUTTON, FIELD -> null;
            };
            if (act == null) {
                return Step.UNCLEAR;
            }
        }
        if (act != Act.FILL) {
            return new Step(act, item.kind(), item.name(), "");
        }
        return !value.isEmpty() && said(value, sentence) ? new Step(act, item.kind(), item.name(), value) : Step.UNCLEAR;
    }

    /** Every word that goes into a field was spoken by the person; the model adds none of its own. */
    private static boolean said(String value, Sentence sentence) {
        Set<String> heard = new HashSet<>(words(sentence.said()));
        sentence.guesses().forEach(guess -> heard.addAll(words(guess)));
        return heard.containsAll(words(value));
    }

    private static List<String> words(String text) {
        return Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")).filter(word -> !word.isEmpty()).toList();
    }

    public static class TooManySentencesException extends RuntimeException {
        TooManySentencesException() {
            super("Too many sentences in one minute");
        }
    }
}
