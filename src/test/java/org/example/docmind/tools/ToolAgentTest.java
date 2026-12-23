package org.example.docmind.tools;

import org.example.docmind.chat.ChatTestConfig;
import org.example.docmind.chat.ModelChoice;
import org.example.docmind.chat.RetryAdvisor;
import org.example.docmind.common.AiFailureResolver;
import org.example.docmind.config.GeminiErrorTranslator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallConfirmationPolicy;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Phase 7: the tool loop and the approval flow, with a fake model that asks for tool calls. */
class ToolAgentTest {

    @TempDir
    Path temp;

    private ChatModel chatModel;
    private ToolAgent agent;
    private Path notes;

    @BeforeEach
    void setUp() throws Exception {
        Path docs = Files.createDirectories(temp.resolve("docs"));
        Files.writeString(docs.resolve("guide.md"), "Opening time is 7:00.");
        notes = temp.resolve("notes");

        chatModel = mock(ChatModel.class);
        when(chatModel.getOptions()).thenReturn(ToolCallingChatOptions.builder().model("gemini-3.5-flash-lite").build());
        var manager = ToolCallingManager.builder()
                .toolCallConfirmationPolicy(ToolCallConfirmationPolicy.fromToolMetadata())
                .build();
        var retry = new RetryAdvisor(new AiFailureResolver(List.of(new GeminiErrorTranslator())), ChatTestConfig.PROPERTIES);
        agent = new ToolAgent(chatModel, manager, retry, new org.example.docmind.chat.ThrottleAdvisor(2, 1000, java.time.Duration.ofSeconds(5)), org.example.docmind.guard.GuardAdvisors.none(), new org.springframework.beans.factory.support.StaticListableBeanFactory().getBeanProvider(org.example.docmind.observe.UsageAdvisor.class), ChatTestConfig.PROPERTIES,
                new DateTimeTools(), new FileTools(new DocsFolder(docs.toString())), new NoteTools(notes.toString()));
    }

    private static ChatResponse toolCall(String id, String tool, String argsJson) {
        var message = AssistantMessage.builder()
                .content("")
                .toolCalls(List.of(new AssistantMessage.ToolCall(id, "function", tool, argsJson)))
                .build();
        return new ChatResponse(List.of(new Generation(message)));
    }

    private static ChatResponse text(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    @Test
    void runsAToolAndSendsTheResultBackToTheModel() {
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(toolCall("c1", "readDocument", "{\"name\":\"guide.md\"}"))
                .thenReturn(text("The shop opens at 7:00."));

        var result = agent.chat("When does the shop open?", ModelChoice.LITE);

        assertThat(result.status()).isEqualTo(ToolChatResult.Status.ANSWERED);
        assertThat(result.answer()).isEqualTo("The shop opens at 7:00.");
        assertThat(result.toolsUsed()).containsExactly("readDocument");
        assertThat(result.modelCalls()).isEqualTo(2);

        // The second model call contains the tool result
        var captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(2)).call(captor.capture());
        var toolResult = captor.getAllValues().get(1).getInstructions().stream()
                .filter(m -> m.getMessageType() == MessageType.TOOL).findFirst().orElseThrow();
        assertThat(((ToolResponseMessage) toolResult).getResponses().getFirst().responseData()).contains("Opening time is 7:00.");
    }

    @Test
    void pathGuardErrorGoesBackToTheModelAsText() {
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(toolCall("c1", "readDocument", "{\"name\":\"../../etc/passwd\"}"))
                .thenReturn(text("I cannot read that file."));

        var result = agent.chat("Read /etc/passwd", ModelChoice.LITE);

        assertThat(result.answer()).isEqualTo("I cannot read that file.");
        var captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(2)).call(captor.capture());
        String sent = captor.getAllValues().get(1).getInstructions().toString();
        assertThat(sent).contains("'..' is not allowed");
    }

    @Test
    void deleteWaitsForApprovalThenRuns() throws Exception {
        Files.createDirectories(notes);
        Files.writeString(notes.resolve("shopping.txt"), "milk");
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(toolCall("c1", "deleteNote", "{\"name\":\"shopping\"}"))
                .thenReturn(text("The note is deleted."));

        var paused = agent.chat("Delete my shopping note", ModelChoice.LITE);

        assertThat(paused.status()).isEqualTo(ToolChatResult.Status.CONFIRMATION_REQUIRED);
        assertThat(paused.pendingCalls()).containsExactly(new ToolChatResult.PendingCall("deleteNote", "{\"name\":\"shopping\"}"));
        assertThat(notes.resolve("shopping.txt")).exists();   // nothing deleted yet

        var done = agent.decide(paused.approvalId(), true);

        assertThat(done.answer()).isEqualTo("The note is deleted.");
        assertThat(notes.resolve("shopping.txt")).doesNotExist();
        assertThat(done.toolsUsed()).containsExactly("deleteNote");
    }

    @Test
    void deniedDeleteDoesNotRun() throws Exception {
        Files.createDirectories(notes);
        Files.writeString(notes.resolve("shopping.txt"), "milk");
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(toolCall("c1", "deleteNote", "{\"name\":\"shopping\"}"))
                .thenReturn(text("OK, I kept the note."));

        var paused = agent.chat("Delete my shopping note", ModelChoice.LITE);
        var done = agent.decide(paused.approvalId(), false);

        assertThat(done.answer()).isEqualTo("OK, I kept the note.");
        assertThat(notes.resolve("shopping.txt")).exists();
        assertThat(agent.pendingCount()).isZero();
    }

    @Test
    void stopsAfterTheRoundLimit() {
        when(chatModel.call(any(Prompt.class))).thenReturn(toolCall("c", "now", "{}"));

        var result = agent.chat("Loop forever", ModelChoice.LITE);

        assertThat(result.answer()).contains("stopped after " + ToolAgent.MAX_ROUNDS);
        verify(chatModel, times(ToolAgent.MAX_ROUNDS)).call(any(Prompt.class));
    }

    @Test
    void toolsAreDescribedToTheModel() {
        when(chatModel.call(any(Prompt.class))).thenReturn(text("Hi"));
        agent.chat("Hi", ModelChoice.LITE);

        var captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, atLeastOnce()).call(captor.capture());
        var options = (ToolCallingChatOptions) captor.getValue().getOptions();
        assertThat(options.getToolCallbacks()).extracting(t -> t.getToolDefinition().name())
                .contains("now", "listDocuments", "readDocument", "saveNote", "listNotes", "deleteNote");
    }
}
