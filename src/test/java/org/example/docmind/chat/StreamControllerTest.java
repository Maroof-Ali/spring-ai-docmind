package org.example.docmind.chat;

import com.google.genai.errors.ClientException;
import com.google.genai.errors.ServerException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import reactor.core.publisher.Flux;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Phase 3: the streaming endpoint with a fake streaming model. No call to Gemini. */
@WebMvcTest(StreamController.class)
@Import(ChatTestConfig.class)
class StreamControllerTest {

    @MockitoBean
    ChatModel chatModel;

    @Autowired
    MockMvc mvc;

    @BeforeEach
    void defaultOptions() {
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().model("gemini-3.5-flash-lite").build());
    }

    private static ChatResponse piece(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    /** Run the stream request and return the whole event-stream text. */
    private String streamBody(String message) throws Exception {
        var started = mvc.perform(get("/api/chat/stream").param("message", message))
                .andExpect(request().asyncStarted())
                .andReturn();
        mvc.perform(asyncDispatch(started)).andExpect(status().isOk());
        return started.getResponse().getContentAsString();
    }

    @Test
    void chunksArriveInOrderWithSpacesKeptThenDone() throws Exception {
        when(chatModel.stream(any(Prompt.class))).thenReturn(Flux.just(piece("Hello"), piece(" world"), piece("!\nBye")));

        String body = streamBody("Hi");

        assertThat(body).containsSubsequence(
                "event:chunk", "\"text\":\"Hello\"",
                "event:chunk", "\"text\":\" world\"",
                "event:chunk", "\"text\":\"!\\nBye\"",
                "event:done");
        assertThat(body).doesNotContain("event:failure");
    }

    @Test
    void rateLimitBecomesAFailureEventWithoutRetry() throws Exception {
        var rateLimited = new RuntimeException("Failed to generate content",
                new ClientException(429, "RESOURCE_EXHAUSTED", "quota"));
        when(chatModel.stream(any(Prompt.class))).thenReturn(Flux.error(rateLimited));

        String body = streamBody("Hi");

        assertThat(body).contains("event:failure", "\"status\":429", "Free tier limit reached");
        assertThat(body).doesNotContain("event:done");
        verify(chatModel, times(1)).stream(any(Prompt.class));
    }

    @Test
    void busyBeforeFirstChunkIsRetried() throws Exception {
        var busy = new RuntimeException("Failed to generate content", new ServerException(503, "UNAVAILABLE", "busy"));
        when(chatModel.stream(any(Prompt.class)))
                .thenReturn(Flux.error(busy))
                .thenReturn(Flux.just(piece("second try worked")));

        String body = streamBody("Hi");

        assertThat(body).contains("second try worked", "event:done");
        verify(chatModel, times(2)).stream(any(Prompt.class));
    }

    @Test
    void busyAfterFirstChunkIsNotRetried() throws Exception {
        var busy = new RuntimeException("Failed to generate content", new ServerException(503, "UNAVAILABLE", "busy"));
        when(chatModel.stream(any(Prompt.class)))
                .thenReturn(Flux.concat(Flux.just(piece("Half an ans")), Flux.error(busy)));

        String body = streamBody("Hi");

        assertThat(body).contains("Half an ans", "event:failure", "\"status\":503");
        verify(chatModel, times(1)).stream(any(Prompt.class));
    }

    @Test
    void blankMessageIsAJson400() throws Exception {
        mvc.perform(get("/api/chat/stream").param("message", " "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verify(chatModel, never()).stream(any(Prompt.class));
    }
}
