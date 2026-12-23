package org.example.docmind.eval;

import org.example.docmind.eval.ComparisonRunner.Output;
import org.example.docmind.eval.ComparisonRunner.Task;
import org.example.docmind.extract.DocSummary;
import org.example.docmind.extract.Level;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Phase 18: the simple rules that decide "correct" in the comparison, and the CSV format. No API call. */
class ComparisonRulesTest {

    @Test
    void textMustContainEveryFactIgnoringCase() {
        assertThat(ModelComparisonTest.has("Saturday 8:00 to 14:00, CLOSED on Sunday", "8", "14", "clos")).isTrue();
        assertThat(ModelComparisonTest.has("Saturday 8:00 to 14:00", "8", "14", "clos")).isFalse();
        assertThat(ModelComparisonTest.has(null, "42")).isFalse();
    }

    @Test
    void aSummaryMustKeepTheSizeRules() {
        var good = new DocSummary("T", List.of("a", "b", "c"), List.of("1", "2", "3"), Level.BEGINNER);
        var tooManyPoints = new DocSummary("T", List.of("a", "b", "c"), List.of("1", "2", "3", "4", "5", "6"), Level.BEGINNER);

        assertThat(ModelComparisonTest.goodSummary(new Output(null, good, List.of()))).isTrue();
        assertThat(ModelComparisonTest.goodSummary(new Output(null, tooManyPoints, List.of()))).isFalse();
        assertThat(ModelComparisonTest.goodSummary(new Output("text only", null, List.of()))).isFalse();
    }

    @Test
    void csvHasOneLinePerRun() {
        var row = new ModelComparisonTest.Row("m", "spring-ai", Task.CHAT, 1, true, 900, 1, 70, 3, 0.000028, "m", "");

        assertThat(ModelComparisonTest.csv(List.of(row))).isEqualTo(
                "model,framework,task,run,correct,time_ms,model_calls,tokens_in,tokens_out,cost_usd,models_used,error\n"
                        + "m,spring-ai,chat,1,true,900,1,70,3,0.000028,m,\n");
    }
}
