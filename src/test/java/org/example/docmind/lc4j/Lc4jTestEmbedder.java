package org.example.docmind.lc4j;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;

import java.util.List;
import java.util.Locale;

/** A tiny bag-of-words embedder for tests (like common/FakeEmbeddingModel on the Spring AI side). */
class Lc4jTestEmbedder implements EmbeddingModel {

    private static final int DIMENSIONS = 64;

    @Override
    public Response<List<Embedding>> embedAll(List<TextSegment> segments) {
        return Response.from(segments.stream().map(s -> vector(s.text())).toList());
    }

    private static Embedding vector(String text) {
        float[] v = new float[DIMENSIONS];
        for (String word : text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (word.length() > 3) {
                v[Math.floorMod(word.replaceAll("s$", "").hashCode(), DIMENSIONS)] += 1;
            }
        }
        v[DIMENSIONS - 1] += 0.01f;   // never an all-zero vector
        return Embedding.from(v);
    }
}
