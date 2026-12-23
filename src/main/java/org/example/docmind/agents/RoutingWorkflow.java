package org.example.docmind.agents;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import org.example.docmind.chat.ModelChoice;
import org.example.docmind.rag.RagService;
import org.example.docmind.tools.ToolAgent;
import org.example.docmind.tools.ToolChatResult;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Pattern 2, routing: one cheap call classifies the input, then code sends it to the handler that fits.
 * Each handler can have its own prompt, tools or model, and none of them must handle everything.
 */
@Service
public class RoutingWorkflow {

    public enum Category { CHAT, DOCUMENTS, TOOLS }

    public record Route(@JsonPropertyDescription("""
                                CHAT: general knowledge, small talk, writing help.
                                DOCUMENTS: questions about Acme Coffee: the staff handbook, opening hours, prices, rules.
                                TOOLS: needs the current date or time, listing or reading files, or saving, listing or deleting notes.""")
                        Category category,
                        @JsonPropertyDescription("One short sentence: why this category") String reason) {
    }

    public record Output(Category route, String reason, String answer) {
    }

    private final Workflows ai;
    private final RagService rag;
    private final ToolAgent tools;

    public RoutingWorkflow(Workflows ai, RagService rag, ToolAgent tools) {
        this.ai = ai;
        this.rag = rag;
        this.tools = tools;
    }

    public Output run(String question, List<String> steps) {
        Route route = ai.entity("Classify the user's message into exactly one category.", question, Route.class);
        // Model output is untrusted: an unknown or missing category falls back to plain chat.
        Category category = route.category() == null ? Category.CHAT : route.category();
        steps.add("1. classify: " + category + " (" + route.reason() + ")");

        String answer = switch (category) {
            case DOCUMENTS -> rag.ask(question, null, null, ModelChoice.LITE).answer();
            case TOOLS -> {
                ToolChatResult result = tools.chat(question, ModelChoice.LITE);
                yield result.status() == ToolChatResult.Status.ANSWERED
                        ? result.answer()
                        : "This needs your approval. Use POST /api/tools/chat to continue.";
            }
            case CHAT -> ai.text("You are a helpful assistant. Answer briefly in plain English.", question, 0.7);
        };
        steps.add("2. handler: " + category);
        return new Output(category, route.reason(), answer);
    }
}
