package org.example.docmind.chat;

import com.google.genai.errors.ClientException;
import com.google.genai.errors.ServerException;
import org.example.docmind.common.AiFailureResolver;
import org.example.docmind.config.GeminiErrorTranslator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Retry and fallback rules, with a fake model that fails on purpose. No call to Gemini. */
class ResilientChatTest {

    private static final String LITE = "gemini-3.5-flash-lite";
    private static final String FLASH = "gemini-3.8-flash";

    private ChatModel chatModel;
    private ResilientChat resilientChat;

    @BeforeEach
    void setUp() {
        chatModel = mock(ChatModel.class);
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().model(LITE).maxTokens(1024).build());
        var resolver = new AiFailureResolver(List.of(new GeminiErrorTranslator()));
        var retryAdvisor = new RetryAdvisor(resolver, ChatTestConfig.PROPERTIES);
        resilientChat = new ResilientChat(ChatClient.builder(chatModel).build(), retryAdvisor, new ThrottleAdvisor(2, 1000, java.time.Duration.ofSeconds(5)), ChatTestConfig.PROPERTIES);
    }

    /** Spring AI wraps Gemini SDK errors like this. */
    private static RuntimeException busy() {
        return new RuntimeException("Failed to generate content", new ServerException(503, "UNAVAILABLE", "high demand"));
    }

    private static RuntimeException rateLimited() {
        return new RuntimeException("Failed to generate content", new ClientException(429, "RESOURCE_EXHAUSTED", "quota"));
    }

    private static ChatResponse answer(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private static Prompt forModel(String model) {
        return argThat(p -> p != null && model.equals(p.getOptions().getModel()));
    }

    @Test
    void busyTwiceThenOkAnswersOnTheThirdTry() {
        when(chatModel.call(any(Prompt.class))).thenThrow(busy(), busy()).thenReturn(answer("finally"));

        var result = resilientChat.send(ModelChoice.LITE, null, p -> p.user("Hi"));

        assertThat(result.answer()).isEqualTo("finally");
        assertThat(result.model()).isEqualTo(LITE);
        verify(chatModel, times(3)).call(any(Prompt.class));
    }

    @Test
    void flashStillBusyFallsBackToLite() {
        when(chatModel.call(forModel(FLASH))).thenThrow(busy());
        when(chatModel.call(forModel(LITE))).thenReturn(answer("from lite"));

        var result = resilientChat.send(ModelChoice.FLASH, null, p -> p.user("Hi"));

        assertThat(result.answer()).isEqualTo("from lite");
        assertThat(result.model()).isEqualTo(LITE);
        verify(chatModel, times(3)).call(forModel(FLASH));
        verify(chatModel, times(1)).call(forModel(LITE));
    }

    @Test
    void rateLimitIsNotRetried() {
        when(chatModel.call(any(Prompt.class))).thenThrow(rateLimited());

        assertThatThrownBy(() -> resilientChat.send(ModelChoice.FLASH, null, p -> p.user("Hi")))
                .hasRootCauseInstanceOf(ClientException.class);
        verify(chatModel, times(1)).call(any(Prompt.class));
    }

    @Test
    void liteAlwaysBusyStopsAfterThreeTries() {
        when(chatModel.call(any(Prompt.class))).thenThrow(busy());

        assertThatThrownBy(() -> resilientChat.send(ModelChoice.LITE, null, p -> p.user("Hi")))
                .hasRootCauseInstanceOf(ServerException.class);
        verify(chatModel, times(3)).call(any(Prompt.class));
    }
}
