package org.example.docmind.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;

/**
 * Builds the {@link ChatClient} the rest of the app uses.
 *
 * Spring AI's auto-configuration already created a {@code ChatModel} (Gemini, from the starter
 * and application.yaml) and a {@code ChatClient.Builder} that wraps it.
 * Here we add the default system message that every request gets.
 */
@Configuration
@EnableConfigurationProperties({ModelProperties.class, org.example.docmind.observe.PricingProperties.class})
public class ChatConfig {

    @Bean
    ChatClient chatClient(ChatClient.Builder builder,
                          @Value("classpath:prompts/system.st") Resource systemPrompt,
                          ObjectProvider<SimpleLoggerAdvisor> devLogger) {
        builder.defaultSystem(systemPrompt);
        // Phase 14: only in profile "dev" (see observe/DevLoggingConfig)
        devLogger.ifAvailable(builder::defaultAdvisors);
        return builder.build();
    }
}
