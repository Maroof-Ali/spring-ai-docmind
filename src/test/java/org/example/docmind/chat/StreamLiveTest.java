package org.example.docmind.chat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Streams one short answer from the real Gemini API (1 request of free quota).
 * Skipped by ./mvnw test. Run with: ./mvnw test -Dgroups=live
 */
@Tag("live")
@EnabledIfEnvironmentVariable(named = "GEMINI_API_KEY", matches = ".+")
@SpringBootTest
class StreamLiveTest {

    @Autowired
    ResilientChat resilientChat;

    @Test
    void geminiStreamsAnAnswer() {
        var pieces = resilientChat
                .stream(ModelChoice.LITE, p -> p.user("Count from 1 to 20, separated by spaces."))
                .collectList()
                .block(Duration.ofSeconds(90));

        assertThat(pieces).isNotEmpty();
        String text = String.join("", pieces);
        assertThat(text).contains("1").contains("20");
        System.out.println("Gemini sent " + pieces.size() + " chunks: " + text);
    }
}
