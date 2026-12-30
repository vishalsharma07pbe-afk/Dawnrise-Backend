package com.dawnrise.school.voice;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** What the app sends for one spoken sentence, and the one step it gets back. */
public final class VoiceModels {
    private VoiceModels() {
    }

    /** The only things a sentence can turn into. The app decides what each one does, and asks before any change. */
    public enum Act { TASK, OPEN, PRESS, FILL, READ, LIST, SCROLL, BACK, CLOSE, HELP, OUTSIDE, UNCLEAR }

    /** What a name on the screen is. */
    public enum Kind { TASK, PAGE, TAB, BUTTON, FIELD, SECTION, ROW }

    public record Item(@NotNull Kind kind, @NotBlank @Size(max = 90) String name) {
    }

    public record Turn(@NotBlank @Size(max = 200) String said, @NotNull @Size(max = 200) String did) {
    }

    public record Sentence(@NotBlank @Size(max = 200) String said,
                           @NotNull @Size(max = 3) List<@NotBlank @Size(max = 200) String> guesses,
                           @NotNull @Size(max = 90) String page,
                           @NotNull @Size(max = 160) List<@NotNull @Valid Item> items,
                           @NotNull @Size(max = 3) List<@NotNull @Valid Turn> before) {
    }

    public record Step(Act act, Kind kind, String name, String value) {
        static final Step UNCLEAR = new Step(Act.UNCLEAR, null, "", "");

        static Step of(Act act) {
            return new Step(act, null, "", "");
        }
    }

    public record Settings(boolean understands, VoiceProperties.OnlineSpeech onlineSpeech) {
    }
}
