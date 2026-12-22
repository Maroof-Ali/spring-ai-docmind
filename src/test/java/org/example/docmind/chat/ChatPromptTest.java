package org.example.docmind.chat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 2: checks what we send to the model (system message, template, options).
 * The mocked ChatModel records the Prompt so we can look inside. No call to Gemini.
 */
@WebMvcTest(ChatController.class)
@Import(ChatTestConfig.class)
class ChatPromptTest {

    @MockitoBean
    ChatModel chatModel;

    @Autowired
    MockMvc mvc;

    @BeforeEach
    void fakeModel() {
        var defaults = ChatOptions.builder().model("gemini-3.5-flash-lite").maxTokens(1024).build();
        when(chatModel.getOptions()).thenReturn(defaults);
        when(chatModel.getDefaultOptions()).thenReturn(defaults);
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("fake answer")))));
    }

    /** The Prompt the model received on its last call. */
    private Prompt sentPrompt() {
        var captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        return captor.getValue();
    }

    @Test
    void everyRequestGetsTheDefaultSystemMessage() throws Exception {
        mvc.perform(get("/api/chat").param("message", "Hi")).andExpect(status().isOk());

        var messages = sentPrompt().getInstructions();
        assertThat(messages.getFirst().getMessageType()).isEqualTo(MessageType.SYSTEM);
        assertThat(messages.getFirst().getText()).contains("You are DocMind");
        assertThat(messages.getLast().getMessageType()).isEqualTo(MessageType.USER);
        assertThat(messages.getLast().getText()).isEqualTo("Hi");
    }

    @Test
    void explainFillsTheTemplateWithTopicAndLevel() throws Exception {
        mvc.perform(post("/api/chat/explain")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"topic\": \"embeddings\", \"level\": \"beginner\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("fake answer"));

        String userText = sentPrompt().getUserMessage().getText();
        assertThat(userText).contains("Explain the topic \"embeddings\"");
        assertThat(userText).contains("at the BEGINNER level");
        assertThat(userText).doesNotContain("{topic}");
    }

    @Test
    void explainRejectsMissingLevel() throws Exception {
        mvc.perform(post("/api/chat/explain")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"topic\": \"embeddings\"}"))
                .andExpect(status().isBadRequest());

        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void flashAndTemperatureReachTheRequestOptions() throws Exception {
        mvc.perform(get("/api/chat").param("message", "Hi").param("model", "flash").param("temperature", "1.5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.model").value("gemini-3.8-flash"));

        var options = sentPrompt().getOptions();
        assertThat(options.getModel()).isEqualTo("gemini-3.8-flash");
        assertThat(options.getTemperature()).isEqualTo(1.5);
        // Request options are merged with the defaults: max tokens is still 1024.
        assertThat(options.getMaxTokens()).isEqualTo(1024);
    }

    @Test
    void unknownModelIs400() throws Exception {
        mvc.perform(get("/api/chat").param("message", "Hi").param("model", "gpt"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Unknown model 'gpt'. Use 'lite' or 'flash'."));
    }

    @Test
    void temperatureAbove2Is400() throws Exception {
        mvc.perform(get("/api/chat").param("message", "Hi").param("temperature", "3"))
                .andExpect(status().isBadRequest());

        verify(chatModel, never()).call(any(Prompt.class));
    }
}
