package org.example.docmind.eval;

import org.example.docmind.chat.ChatTestConfig;
import org.example.docmind.chat.ModelChoice;
import org.example.docmind.chat.RetryAdvisor;
import org.example.docmind.chat.ThrottleAdvisor;
import org.example.docmind.common.AiFailureResolver;
import org.example.docmind.config.GeminiErrorTranslator;
import org.example.docmind.observe.UsageAdvisor;
import org.example.docmind.rag.RagAnswer;
import org.example.docmind.rag.RagService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Phase 15: the scoring logic with a fake RAG answer and a fake judge. No API call. */
class RagEvaluationTest {

    private final EvalQuestion question = new EvalQuestion(1, "How many holiday days?", "25 days.", "handbook.md");

    private RagEvaluation evaluation(RagService rag, String... judgeReplies) {
        var judgeModel = mock(ChatModel.class);
        when(judgeModel.getOptions()).thenReturn(ChatOptions.builder().model("m").build());
        if (judgeReplies.length > 0) {
            var stub = when(judgeModel.call(any(Prompt.class)));
            for (String r : judgeReplies) {
                stub = stub.thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(r)))));
            }
        }
        var retry = new RetryAdvisor(new AiFailureResolver(List.of(new GeminiErrorTranslator())), ChatTestConfig.PROPERTIES);
        return new RagEvaluation(rag, ChatClient.builder(judgeModel), retry, new ThrottleAdvisor(2, 1000, Duration.ofSeconds(5)),
                new StaticListableBeanFactory().getBeanProvider(UsageAdvisor.class));
    }

    private static RagService ragAnswering(String answer, String file, boolean withContext) {
        var rag = mock(RagService.class);
        var sources = file == null ? List.<RagAnswer.Source>of() : List.of(new RagAnswer.Source(file, null, 0.8));
        when(rag.askDetailed(anyString(), any(), any(), any(ModelChoice.class))).thenReturn(new RagService.Detailed(
                new RagAnswer(answer, sources, "m", "q"),
                withContext ? List.of(new Document("Full-time staff get 25 days.")) : List.of()));
        return rag;
    }

    @Test
    void scoresSourceRelevancyAndFactsSeparately() {
        var score = evaluation(ragAnswering("25 days.", "handbook.md", true), "YES", "NO").score(question);

        assertThat(score.sourceHit()).isTrue();
        assertThat(score.relevant()).isTrue();
        assertThat(score.factual()).isFalse();
        assertThat(score.points()).isEqualTo(2);
    }

    @Test
    void aJudgeAnswerWithExtraWordsCountsAsNo() {
        // Spring AI compares the judge's whole answer with "yes": "Yes, it is relevant." is a NO.
        var score = evaluation(ragAnswering("25 days.", "handbook.md", true), "Yes, it is relevant.", "yes").score(question);

        assertThat(score.relevant()).isFalse();
        assertThat(score.factual()).isTrue();
    }

    @Test
    void notFoundGetsNoJudgeCallsAndZeroForRelevancyAndFacts() {
        var score = evaluation(ragAnswering(RagService.NOT_FOUND, null, false)).score(question);

        assertThat(score.points()).isZero();
    }

    @Test
    void reportShowsATotal() {
        var s = new RagEvaluation.Score(question, "25 days.", List.of(), true, true, false, 3, 100);

        assertThat(RagEvaluation.report(List.of(s), "T")).contains("| 1 | How many holiday days? | yes | yes | **no** | 3 |")
                .contains("Total: 2 / 3 points (67 %)");
        assertThat(RagEvaluation.total(List.of(s))).isEqualTo(2 / 3.0);
    }
}
