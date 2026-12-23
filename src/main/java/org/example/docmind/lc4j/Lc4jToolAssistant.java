package org.example.docmind.lc4j;

import dev.langchain4j.service.Result;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/** Phase 18: an AI Service that may call the document tools. */
public interface Lc4jToolAssistant {

    @SystemMessage("You are DocMind. Use the tools to read the user's documents. Answer briefly.")
    Result<String> chat(@UserMessage String message);
}
