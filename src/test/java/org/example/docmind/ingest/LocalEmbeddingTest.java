package org.example.docmind.ingest;

import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The real local embedding model (all-MiniLM-L6-v2, ONNX, inside the JVM). No API call and no quota,
 * but it needs the model in ./.model-cache (downloaded once on the first run).
 */
@SpringBootTest
class LocalEmbeddingTest {

    @Autowired
    EmbeddingModel embeddingModel;

    @Test
    void gives384NumbersPerText() {
        assertThat(embeddingModel.embed("Hello world")).hasSize(384);
    }

    @Test
    void similarMeaningGivesSimilarVectors() {
        float[] question = embeddingModel.embed("How many vacation days do employees get?");
        float[] related = embeddingModel.embed("Full-time staff get 25 days of paid holiday per year.");
        float[] unrelated = embeddingModel.embed("Espresso is pulled with 18 grams of coffee.");

        double toRelated = cosine(question, related);
        double toUnrelated = cosine(question, unrelated);
        System.out.printf("cosine(question, holiday)=%.3f  cosine(question, espresso)=%.3f%n", toRelated, toUnrelated);
        assertThat(toRelated).isGreaterThan(toUnrelated);
    }

    private static double cosine(float[] a, float[] b) {
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return dot / (Math.sqrt(na) * Math.sqrt(nb));
    }
}
