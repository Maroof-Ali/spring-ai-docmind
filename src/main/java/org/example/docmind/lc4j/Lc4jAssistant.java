package org.example.docmind.lc4j;

import dev.langchain4j.service.Result;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/**
 * Phase 17: a LangChain4j "AI Service". You write only this interface; AiServices.builder(...)
 * creates the class behind it at runtime. The same system message file as the Spring AI ChatClient.
 * Result<String> gives the text plus token usage (and, for RAG, the sources).
 */
public interface Lc4jAssistant {

    @SystemMessage(fromResource = "prompts/system.st")
    Result<String> chat(@UserMessage String message);
}
