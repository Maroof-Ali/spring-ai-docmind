package org.example.docmind.rag;

import java.util.List;

/**
 * Answer from the documents.
 *
 * @param answer      the model's answer, or a fixed "not found" message
 * @param sources     the chunks the answer was built from (file and page; page is null for Markdown)
 * @param model       the model that answered, null when no model was called
 * @param searchQuery the text that was really searched (v2 rewrites the question first)
 */
public record RagAnswer(String answer, List<Source> sources, String model, String searchQuery) {

    public record Source(String file, Object page, double score) {
    }
}
