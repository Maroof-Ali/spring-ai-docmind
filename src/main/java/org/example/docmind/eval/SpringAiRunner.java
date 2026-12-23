package org.example.docmind.eval;

import org.example.docmind.chat.ModelChoice;
import org.example.docmind.chat.ResilientChat;
import org.example.docmind.extract.ExtractService;
import org.example.docmind.rag.RagService;
import org.example.docmind.tools.ToolAgent;
import org.springframework.stereotype.Component;

/** Phase 18: the comparison tasks with the Spring AI code from phases 1, 4, 7 and 9. */
@Component
public class SpringAiRunner implements ComparisonRunner {

    private final ResilientChat chat;
    private final ExtractService extract;
    private final ToolAgent tools;
    private final RagService rag;

    public SpringAiRunner(ResilientChat chat, ExtractService extract, ToolAgent tools, RagService rag) {
        this.chat = chat;
        this.extract = extract;
        this.tools = tools;
        this.rag = rag;
    }

    @Override
    public String framework() {
        return "spring-ai";
    }

    @Override
    public Output chat(String message, ModelChoice model) {
        return Output.text(chat.send(model, null, p -> p.user(message)).answer());
    }

    @Override
    public Output summarise(String text, ModelChoice model) {
        var summary = extract.summarise(text, model).value();
        return new Output(null, summary, java.util.List.of());
    }

    @Override
    public Output useTools(String message, ModelChoice model) {
        var result = tools.chat(message, model);
        return new Output(result.answer(), null, result.toolsUsed());
    }

    @Override
    public Output ask(String question, ModelChoice model) {
        return Output.text(rag.ask(question, null, null, model).answer());
    }
}
