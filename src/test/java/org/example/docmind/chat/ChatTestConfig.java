package org.example.docmind.chat;

import org.example.docmind.common.AiFailureResolver;
import org.example.docmind.common.GlobalExceptionHandler;
import org.example.docmind.config.GeminiErrorTranslator;
import org.example.docmind.config.ModelProperties;
import org.example.docmind.session.ConversationMemory;
import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.InMemorySessionRepository;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.Resource;

import java.time.Duration;

/**
 * Beans the chat web tests need, built on top of a mocked ChatModel.
 * Same setup as ChatConfig, but with no wait between retries so tests stay fast.
 */
@TestConfiguration
@Import({GlobalExceptionHandler.class, AiFailureResolver.class, GeminiErrorTranslator.class, ResilientChat.class,
        RetryAdvisor.class, ThrottleAdvisor.class, ConversationMemory.class,
        org.example.docmind.guard.GuardAdvisors.class, org.example.docmind.observe.UsageAdvisor.class,
        org.example.docmind.observe.UsageTracker.class, org.example.docmind.observe.CostCalculator.class})
@org.springframework.boot.context.properties.EnableConfigurationProperties(org.example.docmind.observe.PricingProperties.class)
public class ChatTestConfig {

    public static final ModelProperties PROPERTIES = new ModelProperties(
            new ModelProperties.Models("gemini-3.5-flash-lite", "gemini-3.8-flash"),
            new ModelProperties.Retry(3, Duration.ZERO));

    @Bean
    ChatClient chatClient(ChatModel chatModel, @Value("classpath:prompts/system.st") Resource systemPrompt) {
        return ChatClient.builder(chatModel).defaultSystem(systemPrompt).build();
    }

    /** Conversation memory kept in memory (no database) for web tests. */
    @Bean
    SessionService sessionService() {
        return DefaultSessionService.builder()
                .sessionRepository(InMemorySessionRepository.builder().build())
                .build();
    }

    @Bean
    ModelProperties modelProperties() {
        return PROPERTIES;
    }
}
