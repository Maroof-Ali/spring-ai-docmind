package org.example.docmind.lc4j;

import dev.langchain4j.service.Result;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/** Phase 17: RAG. The retrieval augmentor (set in Lc4jConfig) adds the matching chunks to the user message. */
public interface Lc4jDocAssistant {

    @SystemMessage(fromResource = "prompts/system.st")
    Result<String> ask(@UserMessage String question);
}
