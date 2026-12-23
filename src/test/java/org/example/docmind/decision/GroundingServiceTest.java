package org.example.docmind.decision;

import org.example.docmind.chat.ThrottleAdvisor;
import org.example.docmind.common.BadRequestException;
import org.example.docmind.observe.CostCalculator;
import org.example.docmind.observe.PricingProperties;
import org.example.docmind.observe.UsageTracker;
import org.example.docmind.rag.RagService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.decision.DecisionModel;
import org.springframework.ai.decision.DecisionPrompt;
import org.springframework.ai.decision.DecisionResponse;
import org.springframework.ai.decision.answer.RefusalAnswer;
import org.springframework.ai.decision.answer.ScoreAnswer;
import org.springframework.ai.decision.answer.YesNoAnswer;
import org.springframework.ai.decision.input.FieldsInput;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Phase 16: grounding check with a mocked DecisionModel. No API call. */
class GroundingServiceTest {

    private final DecisionModel decisionModel = mock(DecisionModel.class);
    private final PricingProperties prices = new PricingProperties(Map.of(), Map.of());
    private final UsageTracker usage = new UsageTracker(new CostCalculator(prices), prices);
    private final GroundingService service = new GroundingService(decisionModel, mock(RagService.class),
            mock(VectorStore.class), new ThrottleAdvisor(2, 1000, Duration.ofSeconds(5)), usage, "gemini-decision-1", 4);

    private final List<Document> context = List.of(
            new Document("Full-time staff get 25 days of paid holiday.", Map.of("source", "handbook.md")));

    private void decisionReturns(java.util.function.Function<DecisionPrompt, DecisionResponse> answer) {
        when(decisionModel.call(any(DecisionPrompt.class))).thenAnswer(inv -> answer.apply(inv.getArgument(0)));
    }

    @Test
    void groundedAnswerGetsYesAndAHighScore() {
        // Score levels count from 0: value 3.9 of levels 0..4 is "5" on our 1..5 scale.
        decisionReturns(p -> DecisionResponse.builder(p)
                .answer(GroundingService.GROUNDED, YesNoAnswer.builder().probability(0.96).build())
                .answer(GroundingService.CONFIDENCE, ScoreAnswer.builder().value(3.9)
                        .probabilities(List.of(0.0, 0.0, 0.02, 0.08, 0.9)).build())
                .build());

        var check = service.check("How many days?", "25 days.", context);

        assertThat(check.grounded()).isTrue();
        assertThat(check.groundedProbability()).isEqualTo(0.96);
        assertThat(check.confidence()).isEqualTo(5);
        assertThat(check.confidenceValue()).isEqualTo(4.9);
        assertThat(check.sources()).containsExactly("handbook.md");
        assertThat(usage.report().get("gemini-decision-1").requests()).isEqualTo(1);
    }

    @Test
    void sendsQuestionAnswerAndContextAsFieldsWithTwoQuestions() {
        decisionReturns(p -> DecisionResponse.builder(p)
                .answer(GroundingService.GROUNDED, YesNoAnswer.builder().probability(0.1).build())
                .answer(GroundingService.CONFIDENCE, ScoreAnswer.builder().value(0.2)
                        .probabilities(List.of(0.8, 0.2, 0.0, 0.0, 0.0)).build())
                .build());

        var check = service.check("How many days?", "40 days.", context);

        var prompt = ArgumentCaptor.forClass(DecisionPrompt.class);
        verify(decisionModel).call(prompt.capture());
        var fields = ((FieldsInput) prompt.getValue().getInstructions()).getFields();
        assertThat(fields).containsKeys("question", "answer", "context");
        assertThat(prompt.getValue().getQuestions()).containsOnlyKeys("grounded", "confidence");
        assertThat(check.grounded()).isFalse();
        assertThat(check.confidence()).isEqualTo(1);
    }

    @Test
    void aRefusalIsReportedNotThrown() {
        decisionReturns(p -> DecisionResponse.builder(p)
                .answer(GroundingService.GROUNDED, RefusalAnswer.builder().reason("SAFETY").build())
                .answer(GroundingService.CONFIDENCE, RefusalAnswer.builder().reason("SAFETY").build())
                .build());

        var check = service.check("q", "a", context);

        assertThat(check.refused()).isTrue();
        assertThat(check.grounded()).isFalse();
    }

    @Test
    void noContextMeansNotGroundedWithoutACall() {
        var check = service.check("q", "a", List.of());

        assertThat(check.grounded()).isFalse();
        verifyNoInteractions(decisionModel);
    }

    @Test
    void emptyAnswerIsABadRequest() {
        assertThatThrownBy(() -> service.checkAnswer("q", " ")).isInstanceOf(BadRequestException.class);
    }
}
