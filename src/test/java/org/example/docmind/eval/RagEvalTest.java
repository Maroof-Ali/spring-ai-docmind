package org.example.docmind.eval;

import org.example.docmind.ingest.IngestService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Phase 15: RAG evaluation suite. Calls Gemini about 30 times (10 questions x 3 calls).
 * Run rarely: ./mvnw test -Dgroups=eval    Report: target/eval-report.md
 */
@Tag("eval")
@SpringBootTest
@TestPropertySource(properties = {
        "docmind.throttle.requests-per-minute=14",   // the real free-tier pace (unit tests use 1000)
        "docmind.throttle.max-wait=90s"})
class RagEvalTest {

    @Autowired
    IngestService ingestService;

    @Autowired
    RagEvaluation evaluation;

    @Autowired
    JsonMapper jsonMapper;

    @Test
    void ragAnswersAreRelevantFactualAndFromTheRightSource() throws Exception {
        ingestService.ingestAll();
        List<EvalQuestion> questions;
        try (var in = new ClassPathResource("eval/questions.json").getInputStream()) {
            questions = jsonMapper.readValue(in, new TypeReference<>() { });
        }

        var scores = evaluation.run(questions);

        String report = RagEvaluation.report(scores, "DocMind RAG evaluation");
        System.out.println(report);
        Files.writeString(Path.of("target/eval-report.md"), report);
        // A low bar on purpose: the suite is for comparing changes, not a strict gate.
        assertThat(RagEvaluation.total(scores)).isGreaterThanOrEqualTo(0.6);
    }

    /** Evaluate the evaluator: a judge that always says "yes" would also give 100 %. (2 Gemini calls) */
    @Test
    void theJudgeCatchesAWrongAnswer() {
        var context = List.of(new org.springframework.ai.document.Document(
                "Holidays\nFull-time staff get 25 days of paid holiday per year."));

        assertThat(evaluation.isFactual("How many holiday days?", context, "Full-time staff get 25 days of paid holiday.")).isTrue();
        assertThat(evaluation.isFactual("How many holiday days?", context, "Full-time staff get 40 days of paid holiday.")).isFalse();
    }
}
