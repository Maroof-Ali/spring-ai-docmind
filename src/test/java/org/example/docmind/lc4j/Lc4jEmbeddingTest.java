package org.example.docmind.lc4j;

import dev.langchain4j.model.embedding.onnx.allminilml6v2.AllMiniLmL6V2EmbeddingModel;
import dev.langchain4j.store.embedding.CosineSimilarity;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Phase 17: LangChain4j's in-process all-MiniLM-L6-v2 runs on the same (pinned) ONNX Runtime as
 * Spring AI's transformers model. No download: the model is inside the jar.
 */
class Lc4jEmbeddingTest {

    @Test
    void embedsLocallyWith384Dimensions() {
        var model = new AllMiniLmL6V2EmbeddingModel();

        var holiday = model.embed("How many vacation days do I get?").content();
        var related = model.embed("Full-time staff get 25 days of paid holiday.").content();
        var other = model.embed("The espresso machine is cleaned every day.").content();

        assertThat(holiday.dimension()).isEqualTo(384);
        assertThat(CosineSimilarity.between(holiday, related)).isGreaterThan(CosineSimilarity.between(holiday, other));
    }
}
