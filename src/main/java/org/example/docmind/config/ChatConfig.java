package org.example.docmind.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Builds the {@link ChatClient} the rest of the app uses.
 *
 * Spring AI's auto-configuration already created a {@code ChatModel} (Gemini, from the starter
 * and application.yaml) and a {@code ChatClient.Builder} that wraps it. We only call build().
 * Later phases add a default system message and advisors here.
 */
@Configuration
public class ChatConfig {

    @Bean
    ChatClient chatClient(ChatClient.Builder builder) {
        return builder.build();
    }
}
