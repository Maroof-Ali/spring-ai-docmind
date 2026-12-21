package org.example.docmind.chat;

import org.example.docmind.common.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Tests the chat endpoints with a fake (mocked) ChatModel. No call to Gemini. */
@WebMvcTest(ChatController.class)
@Import({GlobalExceptionHandler.class, ChatControllerTest.TestChatClientConfig.class})
class ChatControllerTest {

    /** Build a real ChatClient on top of the mocked ChatModel, like ChatConfig does. */
    @TestConfiguration
    static class TestChatClientConfig {
        @Bean
        ChatClient chatClient(ChatModel chatModel) {
            return ChatClient.builder(chatModel).build();
        }
    }

    @MockitoBean
    ChatModel chatModel;

    @Autowired
    MockMvc mvc;

    /** ChatClient reads the model's options on every call, so the mock must return some. */
    @BeforeEach
    void defaultOptions() {
        var options = ChatOptions.builder().model("gemini-3.5-flash-lite").maxTokens(1024).build();
        when(chatModel.getOptions()).thenReturn(options);
        when(chatModel.getDefaultOptions()).thenReturn(options);
    }

    @Test
    void chatReturnsTheModelAnswer() throws Exception {
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("Hello from the fake model")))));

        mvc.perform(get("/api/chat").param("message", "Hi"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("Hello from the fake model"));
    }

    @Test
    void blankMessageIsRejectedWithoutCallingTheModel() throws Exception {
        mvc.perform(get("/api/chat").param("message", "   "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void tooLongMessageIsRejected() throws Exception {
        mvc.perform(get("/api/chat").param("message", "x".repeat(2001)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void infoShowsTheDefaultModel() throws Exception {
        mvc.perform(get("/api/chat/info"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.model").value("gemini-3.5-flash-lite"))
                .andExpect(jsonPath("$.maxOutputTokens").value(1024));
    }
}
