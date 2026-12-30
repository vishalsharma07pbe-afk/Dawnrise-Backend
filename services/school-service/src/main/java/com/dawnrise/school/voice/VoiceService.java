package com.dawnrise.school.voice;

import com.dawnrise.school.voice.VoiceModels.Act;
import com.dawnrise.school.voice.VoiceModels.Answer;
import com.dawnrise.school.voice.VoiceModels.AnswerKind;
import com.dawnrise.school.voice.VoiceModels.Item;
import com.dawnrise.school.voice.VoiceModels.Kind;
import com.dawnrise.school.voice.VoiceModels.Question;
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
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.regex.Pattern;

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
        return ask(userId, VoicePrompt.system(roles), VoicePrompt.user(sentence), form(sentence), 120)
                .map(answer -> check(answer, sentence));
    }

    /** General knowledge, for children too. The model gets the question alone: no role, no name, nothing on the screen. */
    public Optional<Answer> answer(long userId, Question question) {
        if (!properties.hasAnswers()) {
            return Optional.empty();
        }
        String said = VoicePrompt.plain(question.said());
        if (LIVE.matcher(said).find()) {
            return Optional.of(new Answer(AnswerKind.LIVE, ""));
        }
        return ask(userId, AnswerPrompt.system(LocalDate.now(clock), properties.getOfficeHolders()), said, AnswerPrompt.FORM, 160)
                .map(answer -> checkAnswer(answer, said, properties.getOfficeHolders()));
    }

    /** These change by the day or the hour, and the model has no news. */
    private static final Pattern LIVE = Pattern.compile("\\b(?:weather|forecast|live score|latest news|today'?s news|"
            + "(?:news|score|match|rain|temperature)\\b.*\\b(?:today|now|tonight|tomorrow|yesterday)|stock price|(?:gold|petrol|diesel) (?:price|rate))\\b",
            Pattern.CASE_INSENSITIVE);
    /** Offices, records and figures that move on after a model was made, whatever the model itself thinks of its answer. */
    private static final Pattern CHANGES = Pattern.compile("\\b(?:current(?:ly)?|now|today|latest|newest|recent(?:ly)?|this year|still|"
            + "prime minister|president|minister|governor|mayor|king|queen|pope|captain|coach|ceo|chief|head of|chairman|chairperson|"
            + "population|richest|champions?|record holder|world record|price|cost)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern WHO = Pattern.compile("\\b(?:who|who's|whos|kaun|name of|name the)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern PAST = Pattern.compile("\\b(?:first|was|were|did|used to|founded|invented|discovered|"
            + "in (?:1\\d|20)\\d\\d)\\b", Pattern.CASE_INSENSITIVE);

    static Answer checkAnswer(JsonNode answer, String said, String officeHolders) {
        AnswerKind kind;
        try {
            kind = AnswerKind.valueOf(answer.path("kind").asString(""));
        } catch (IllegalArgumentException exception) {
            return new Answer(AnswerKind.UNSURE, "");
        }
        if (kind != AnswerKind.FACT && kind != AnswerKind.CHANGES) {
            return new Answer(kind, "");
        }
        String text = answer.path("answer").asString("").replaceAll("https?://\\S+", "").replaceAll("[*_#`<>]", "")
                .replaceAll("\\s+", " ").trim();
        // Cut off by the length limit: whole sentences only.
        if (!text.isEmpty() && !text.matches(".*[.!?]$")) {
            int end = Math.max(text.lastIndexOf(". "), Math.max(text.lastIndexOf("! "), text.lastIndexOf("? ")));
            text = end > 0 ? text.substring(0, end + 1) : text + ".";
        }
        if (text.isEmpty()) {
            return new Answer(AnswerKind.UNSURE, "");
        }
        boolean changes = CHANGES.matcher(said).find() && !PAST.matcher(said).find();
        // Who holds an office now comes only from the list people keep. An old name told to a child is worse than none.
        if (changes && WHO.matcher(said).find() && !namesHolder(text, officeHolders)) {
            return new Answer(AnswerKind.UNSURE, "");
        }
        return new Answer(changes ? AnswerKind.CHANGES : kind, text);
    }

    private static boolean namesHolder(String text, String officeHolders) {
        for (String entry : officeHolders.split(";")) {
            String name = entry.substring(entry.indexOf(':') + 1).trim();
            if (!name.isEmpty() && text.toLowerCase(Locale.ROOT).contains(name.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private Optional<JsonNode> ask(long userId, String system, String user, Map<String, Object> form, int words) {
        if (!allow(userId)) {
            throw new TooManySentencesException();
        }
        if (!places.tryAcquire()) {
            return Optional.empty();
        }
        try {
            return Optional.of(json.readTree(model.ask(system, user, form, words)));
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
