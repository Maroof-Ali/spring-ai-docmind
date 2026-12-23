package org.example.docmind.session;

import com.google.genai.errors.ServerException;
import org.example.docmind.chat.ChatController;
import org.example.docmind.chat.ChatTestConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.session.SessionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Phase 6: memory with a fake model and an in-memory session store. No call to Gemini, no database. */
@WebMvcTest({ChatController.class, SessionController.class})
@Import(ChatTestConfig.class)
@TestPropertySource(properties = {"docmind.session.compact-after-turns=4", "docmind.session.keep-last-turns=2"})
class ConversationMemoryTest {

    @MockitoBean
    ChatModel chatModel;

    @Autowired
    MockMvc mvc;

    @Autowired
    SessionService sessionService;

    private final AtomicInteger answerNumber = new AtomicInteger();

    @BeforeEach
    void fakeModel() {
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().model("gemini-3.5-flash-lite").build());
        when(chatModel.call(any(Prompt.class))).thenAnswer(inv ->
                new ChatResponse(List.of(new Generation(new AssistantMessage("answer " + answerNumber.incrementAndGet())))));
    }

    private void say(String sessionId, String message) throws Exception {
        var request = get("/api/chat").param("message", message);
        if (sessionId != null) {
            request = request.header(ConversationMemory.HEADER, sessionId);
        }
        mvc.perform(request).andExpect(status().isOk());
    }

    /** The messages (without the system message) the model received on its last call. */
    private List<String> lastPromptMessages() {
        var captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, atLeastOnce()).call(captor.capture());
        return captor.getValue().getInstructions().stream()
                .filter(m -> m.getMessageType() != MessageType.SYSTEM)
                .map(m -> m.getMessageType().name().charAt(0) + ":" + m.getText())
                .toList();
    }

    @Test
    void secondTurnSeesTheFirstTurn() throws Exception {
        say("alice", "My name is Alice.");
        say("alice", "What is my name?");

        assertThat(lastPromptMessages()).containsExactly(
                "U:My name is Alice.", "A:answer 1", "U:What is my name?");
    }

    @Test
    void withoutHeaderThereIsNoMemory() throws Exception {
        say(null, "My name is Alice.");
        say(null, "What is my name?");

        assertThat(lastPromptMessages()).containsExactly("U:What is my name?");
    }

    @Test
    void sessionsAreSeparate() throws Exception {
        say("s1", "I like tea.");
        say("s2", "What do I like?");

        assertThat(lastPromptMessages()).containsExactly("U:What do I like?");
    }

    @Test
    void deleteForgetsTheConversation() throws Exception {
        say("bob", "Remember the number 42.");
        mvc.perform(get("/api/chat/session/bob")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));

        mvc.perform(delete("/api/chat/session/bob")).andExpect(status().isNoContent());
        mvc.perform(get("/api/chat/session/bob")).andExpect(status().isNotFound());

        say("bob", "Which number?");
        assertThat(lastPromptMessages()).containsExactly("U:Which number?");
    }

    @Test
    void aRetriedCallStoresTheTurnOnlyOnce() throws Exception {
        var busy = new RuntimeException("Failed to generate content", new ServerException(503, "UNAVAILABLE", "busy"));
        reset(chatModel);
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().model("gemini-3.5-flash-lite").build());
        when(chatModel.call(any(Prompt.class)))
                .thenThrow(busy)
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("ok after retry")))));

        say("carol", "Hello");

        List<Message> stored = sessionService.getActiveMessages("carol");
        assertThat(stored).extracting(Message::getText).containsExactly("Hello", "ok after retry");
    }

    @Test
    void compactionKeepsOnlyTheLastTurns() throws Exception {
        for (int turn = 1; turn <= 6; turn++) {
            say("dave", "message " + turn);
        }
        say("dave", "last question");

        // compact-after-turns=4, keep-last-turns=2 (set above): old turns are gone
        List<String> sent = lastPromptMessages();
        assertThat(sent).doesNotContain("U:message 1", "U:message 2");
        assertThat(sent).endsWith("U:last question");
        assertThat(sent.size()).isLessThanOrEqualTo(2 * 4 + 1);
        System.out.println("After compaction the model saw: " + sent);
    }

    @Test
    void invalidSessionIdIs400() throws Exception {
        mvc.perform(get("/api/chat").param("message", "Hi").header(ConversationMemory.HEADER, "../../etc"))
                .andExpect(status().isBadRequest());
    }
}
