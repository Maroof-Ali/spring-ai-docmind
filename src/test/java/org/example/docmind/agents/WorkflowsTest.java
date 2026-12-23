package org.example.docmind.agents;

import org.example.docmind.chat.ChatTestConfig;
import org.example.docmind.chat.ModelChoice;
import org.example.docmind.chat.ResilientChat;
import org.example.docmind.chat.RetryAdvisor;
import org.example.docmind.chat.ThrottleAdvisor;
import org.example.docmind.common.AiFailureResolver;
import org.example.docmind.common.ApiCallCounter;
import org.example.docmind.config.GeminiErrorTranslator;
import org.example.docmind.rag.RagAnswer;
import org.example.docmind.rag.RagService;
import org.example.docmind.tools.ToolAgent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.StructuredOutputChatOptions;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Phase 10: the workflow patterns with a fake model. Checks the steps, the limits and the call count. */
class WorkflowsTest {

    private ChatModel chatModel;
    private Workflows ai;
    private final List<String> steps = new ArrayList<>();

    @BeforeEach
    void setUp() {
        chatModel = mock(ChatModel.class);
        when(chatModel.getOptions()).thenReturn(StructuredOutputChatOptions.builder().model("gemini-3.5-flash-lite").build());
        var retry = new RetryAdvisor(new AiFailureResolver(List.of(new GeminiErrorTranslator())), ChatTestConfig.PROPERTIES);
        var throttle = new ThrottleAdvisor(2, 1000, Duration.ofSeconds(5));
        ai = new Workflows(new ResilientChat(ChatClient.builder(chatModel).build(), retry, throttle, ChatTestConfig.PROPERTIES));
    }

    private void replies(String... texts) {
        var stub = when(chatModel.call(any(Prompt.class)));
        for (String t : texts) {
            stub = stub.thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(t)))));
        }
    }

    @Test
    void chainRunsThreeStepsAndCountsThreeCalls() {
        replies("- Clean the machine daily", """
                {"items":[{"task":"Back-flush the machine","who":"anyone","when":"daily"}]}""", "- [ ] Back-flush the machine (daily)");

        var counted = ApiCallCounter.count(() -> new ChainWorkflow(ai).run("handbook text", steps));

        assertThat(counted.calls()).isEqualTo(3);
        assertThat(counted.value().actionItems()).hasSize(1);
        assertThat(counted.value().checklist()).contains("[ ]");
    }

    @Test
    void chainGateSkipsTheLastStepWhenThereAreNoActionItems() {
        replies("- The shop sells coffee", "{\"items\":[]}");

        var counted = ApiCallCounter.count(() -> new ChainWorkflow(ai).run("a poem", steps));

        assertThat(counted.calls()).isEqualTo(2);
        assertThat(counted.value().checklist()).isEqualTo("No action items found.");
        assertThat(steps).last().asString().contains("skipped");
    }

    @Test
    void routingSendsDocumentQuestionsToRag() {
        var rag = mock(RagService.class);
        when(rag.ask(anyString(), any(), any(), eq(ModelChoice.LITE)))
                .thenReturn(new RagAnswer("Under the till.", List.of(), "gemini-3.5-flash-lite", "q"));
        replies("{\"category\":\"DOCUMENTS\",\"reason\":\"handbook\"}");

        var out = new RoutingWorkflow(ai, rag, mock(ToolAgent.class)).run("Where is the first aid kit?", steps);

        assertThat(out.route()).isEqualTo(RoutingWorkflow.Category.DOCUMENTS);
        assertThat(out.answer()).isEqualTo("Under the till.");
    }

    @Test
    void routingAsksAgainWhenTheModelLeavesOutTheCategory() {
        var rag = mock(RagService.class);
        // 1st reply breaks the JSON schema (category is required): validateSchema() makes Spring AI ask again.
        replies("{\"reason\":\"unsure\"}", "{\"category\":\"CHAT\",\"reason\":\"small talk\"}", "Hello!");

        var counted = ApiCallCounter.count(() -> new RoutingWorkflow(ai, rag, mock(ToolAgent.class)).run("Hi", steps));

        assertThat(counted.value().route()).isEqualTo(RoutingWorkflow.Category.CHAT);
        assertThat(counted.value().answer()).isEqualTo("Hello!");
        assertThat(counted.calls()).isEqualTo(3);   // the hidden retry also costs a call
        verify(rag, never()).ask(anyString(), any(), any(), any());
    }

    @Test
    void orchestratorNeverRunsMoreThanFourWorkers() {
        var rag = mock(RagService.class);
        when(rag.ask(anyString(), any(), any(), any())).thenReturn(new RagAnswer("ok", List.of(), "m", "q"));
        replies("""
                {"subTasks":[{"question":"a"},{"question":"b"},{"question":""},{"question":"c"},{"question":"d"},{"question":"e"},{"question":"f"}]}""",
                "## Guide");

        var out = new OrchestratorWorkflow(ai, rag).run("Write a guide", steps);

        assertThat(out.workers()).extracting(OrchestratorWorkflow.WorkerResult::question).containsExactly("a", "b", "c", "d");
        verify(rag, times(4)).ask(anyString(), any(), any(), any());
    }

    @Test
    void evaluatorStopsAfterThreeRoundsEvenIfItNeverPasses() {
        String fail = "{\"pass\":false,\"score\":2,\"issues\":[\"too long\"]}";
        replies("draft 1", fail, "draft 2", fail, "draft 3", fail, "never used");

        var counted = ApiCallCounter.count(() -> new EvaluatorOptimizerWorkflow(ai).run("write a note", steps));

        assertThat(counted.calls()).isEqualTo(6);
        assertThat(counted.value().rounds()).hasSize(EvaluatorOptimizerWorkflow.MAX_ROUNDS);
        assertThat(counted.value().passed()).isFalse();
        assertThat(counted.value().finalDraft()).isEqualTo("draft 3");
    }

    @Test
    void evaluatorSendsTheFeedbackIntoTheNextDraftAndStopsWhenItPasses() {
        replies("draft 1", "{\"pass\":false,\"score\":3,\"issues\":[\"add the price\"]}",
                "draft 2", "{\"pass\":true,\"score\":5,\"issues\":[]}");

        var out = new EvaluatorOptimizerWorkflow(ai).run("write a note", steps);

        assertThat(out.passed()).isTrue();
        assertThat(out.rounds()).hasSize(2);
        var captor = org.mockito.ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(4)).call(captor.capture());
        assertThat(captor.getAllValues().get(2).getUserMessage().getText()).contains("draft 1").contains("add the price");
    }
}
