package org.example.docmind.chat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Calls the real Gemini API (1 request of free quota).
 * Skipped by ./mvnw test. Run with: ./mvnw test -Dgroups=live
 */
@Tag("live")
@EnabledIfEnvironmentVariable(named = "GEMINI_API_KEY", matches = ".+")
@SpringBootTest
class ChatLiveTest {

    @Autowired
    ChatClient chatClient;

    @Test
    void geminiRepliesOk() {
        String answer = chatClient.prompt()
                .user("Reply with the word OK and nothing else.")
                .call()
                .content();

        assertThat(answer).isNotNull();
        assertThat(answer.toUpperCase()).contains("OK");
    }
}
