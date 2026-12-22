package org.example.docmind.chat;

import com.fasterxml.jackson.annotation.JsonCreator;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Locale;

/** Body of POST /api/chat/explain: {"topic": "embeddings", "level": "beginner"} */
public record ExplainRequest(
        @NotBlank @Size(max = 200) String topic,
        @NotNull Level level) {

    public enum Level {
        BEGINNER, INTERMEDIATE, EXPERT;

        /** Accept "beginner", "Beginner" or "BEGINNER". */
        @JsonCreator
        public static Level from(String value) {
            return value == null ? null : Level.valueOf(value.trim().toUpperCase(Locale.ROOT));
        }
    }
}
