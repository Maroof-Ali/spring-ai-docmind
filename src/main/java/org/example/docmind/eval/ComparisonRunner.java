package org.example.docmind.eval;

import org.example.docmind.chat.ModelChoice;
import org.example.docmind.extract.DocSummary;

import java.util.List;

/**
 * Phase 18: one framework that can run the four comparison tasks. Spring AI and LangChain4j each
 * implement it, so the comparison test does not depend on either framework.
 */
public interface ComparisonRunner {

    enum Task { CHAT, STRUCTURED, TOOLS, RAG }

    /** What a task produced. Only the fields that fit the task are filled. */
    record Output(String text, DocSummary summary, List<String> toolsUsed) {

        public static Output text(String text) {
            return new Output(text, null, List.of());
        }
    }

    String framework();

    Output chat(String message, ModelChoice model);

    Output summarise(String text, ModelChoice model);

    Output useTools(String message, ModelChoice model);

    Output ask(String question, ModelChoice model);

    default Output run(Task task, String input, ModelChoice model) {
        return switch (task) {
            case CHAT -> chat(input, model);
            case STRUCTURED -> summarise(input, model);
            case TOOLS -> useTools(input, model);
            case RAG -> ask(input, model);
        };
    }
}
