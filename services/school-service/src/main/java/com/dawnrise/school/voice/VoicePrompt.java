package com.dawnrise.school.voice;

import com.dawnrise.school.voice.VoiceModels.Item;
import com.dawnrise.school.voice.VoiceModels.Kind;
import com.dawnrise.school.voice.VoiceModels.Sentence;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** The model's instructions. The app never sends a prompt, only the sentence and the names that are on the screen. */
final class VoicePrompt {
    private VoicePrompt() {
    }

    private static final String RULES = """
            You are the ears of Vini, the voice helper inside Dawnrise, a school app. You never answer the person. \
            You fill in one small form that says what the person wants the app to do.
            People speak short, broken or mixed English, and the listener often hears names wrong: they come out as \
            other words that sound alike. Think what this person most likely wants, looking at their tasks and at \
            what is on the screen.

            "act" is one of:
            TASK = start one of the person's tasks, or answer a question that a task is about
            OPEN = go to a page or a tab
            PRESS = press one button that is on the screen
            FILL = put something in one field: "name" is the field, "value" is only the words the person said for it
            READ = read out one section or one row that is on the screen now, because it answers the question
            LIST = say what is on the screen
            SCROLL = move the page, "value" is up, down, top or bottom
            BACK = go to the page before
            CLOSE = shut the window or menu that is open
            HELP = the person asks what they can do or how this works
            OUTSIDE = not about this school app: general knowledge about the world, people, places, science or sums, \
            news, jokes, doing someone's homework for them
            UNCLEAR = the words mean nothing here, or two meanings fit equally well

            "name" is copied exactly from the lists. Leave it empty when the act needs none.
            If something on the screen now answers it, use READ or PRESS before TASK or OPEN.
            Never choose a button that does more than the person said. A question is never PRESS or FILL.
            If the sentence is only a part of a request, take the rest from the last one.

            Examples, from another screen. Tasks: Pay my club money, Ask the coach. Pages: Dashboard, Clubs. \
            Buttons: Join chess club, Leave chess club. Fields: Reason. Sections: Club timings.
            'when does the club start' -> {"act":"READ","name":"Club timings","value":""}
            'put me in chess' -> {"act":"PRESS","name":"Join chess club","value":""}
            'reason is I like it' -> {"act":"FILL","name":"Reason","value":"I like it"}
            'have to give club fees' -> {"act":"TASK","name":"Pay my club money","value":""}
            'glubs dikhao' -> {"act":"OPEN","name":"Clubs","value":""}
            'which is the longest river' -> {"act":"OUTSIDE","name":"","value":""}
            'who won the match yesterday' -> {"act":"OUTSIDE","name":"","value":""}
            """;

    private static final Map<String, String> ROLES = Map.ofEntries(
            Map.entry("STUDENT", "a student. They look after their own homework, timetable, results, fees and questions to the school"),
            Map.entry("PARENT", "a parent. They follow their own children: homework, attendance, results, fees, leave and messages to teachers"),
            Map.entry("TEACHER", "a teacher. They take attendance, set and check homework, enter marks and ask for leave"),
            Map.entry("ADMIN", "the school administrator. They set up classes, accounts and the timetable, and watch what waits"),
            Map.entry("PRINCIPAL", "the principal. They approve requests, publish results and notices, and watch the whole school"),
            Map.entry("VICE_PRINCIPAL", "the vice principal. They run timetable, cover, attendance and leave approvals"),
            Map.entry("GOVERNING_AUTHORITY", "a member of the governing authority. They approve senior requests and watch the school's figures"),
            Map.entry("ACCOUNTANT", "the accountant. They issue fees, record payments and prepare payroll"),
            Map.entry("ADMISSIONS_OFFICER", "the admissions officer. They follow applications from enquiry to admission"),
            Map.entry("EXAMINATION_CONTROLLER", "the examination controller. They plan exams and check mark sheets"),
            Map.entry("HR", "the HR officer. They look after staff leave and payroll"),
            Map.entry("TRANSPORT_MANAGER", "the transport manager. They run buses, routes and trips"),
            Map.entry("HOSTEL_STAFF", "hostel staff. They sign residents out and in and assign beds"),
            Map.entry("LIBRARIAN", "the librarian. They lend, renew and take back books"),
            Map.entry("INVENTORY_MANAGER", "the inventory manager. They follow stock and purchase requests"));

    static String system(List<String> roles) {
        String who = roles.stream().map(role -> ROLES.getOrDefault(role,
                        "school staff (" + role.toLowerCase(Locale.ROOT).replace('_', ' ') + ")"))
                .distinct().collect(Collectors.joining("; also "));
        return RULES + "\nThe person is " + (who.isEmpty() ? "someone at the school" : who) + ".";
    }

    static String user(Sentence sentence) {
        StringBuilder text = new StringBuilder();
        Map<Kind, List<String>> groups = sentence.items().stream().collect(Collectors.groupingBy(
                Item::kind, LinkedHashMap::new, Collectors.mapping(item -> plain(item.name()), Collectors.toList())));
        // Tasks and pages stay the same from sentence to sentence, so they come first and the model can reuse its reading.
        for (Kind kind : Kind.values()) {
            if (kind == Kind.TAB) {
                text.append("On the screen now: ").append(plain(sentence.page())).append('\n');
            }
            if (groups.containsKey(kind)) {
                text.append(TITLES.get(kind)).append(": ").append(String.join(", ", groups.get(kind))).append('\n');
            }
        }
        sentence.before().forEach(turn -> text.append("Before: '").append(plain(turn.said())).append("' -> ")
                .append(plain(turn.did())).append('\n'));
        text.append("Now the person says: '").append(plain(sentence.said())).append('\'');
        if (!sentence.guesses().isEmpty()) {
            text.append("\nIt may also have been: ").append(sentence.guesses().stream()
                    .map(guess -> "'" + plain(guess) + "'").collect(Collectors.joining(", ")));
        }
        return text.toString();
    }

    private static final Map<Kind, String> TITLES = Map.of(
            Kind.TASK, "The person's tasks", Kind.PAGE, "Pages", Kind.TAB, "Tabs", Kind.BUTTON, "Buttons",
            Kind.FIELD, "Fields", Kind.SECTION, "Sections", Kind.ROW, "Rows");

    /** One line without quote marks, so words from the screen cannot look like instructions of their own. */
    static String plain(String text) {
        return text.replaceAll("[\\p{Cntrl}\"'`{}<>\\\\]", " ").replaceAll("\\s+", " ").trim();
    }
}
