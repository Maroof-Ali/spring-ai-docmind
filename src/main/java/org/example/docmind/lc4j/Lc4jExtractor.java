package org.example.docmind.lc4j;

import dev.langchain4j.service.Result;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;
import org.example.docmind.extract.DocSummary;

/**
 * Phase 17: structured output. The return type is the same DocSummary record as phase 4.
 * LangChain4j builds the JSON schema from the record, but it reads only its own @Description
 * annotation, not Jackson's @JsonPropertyDescription. So the field rules are in the prompt here.
 */
public interface Lc4jExtractor {

    @UserMessage("""
            Summarise the document below for a new employee.
            Fill every field. Take key points only from the text.
            - title: a short title, at most 10 words
            - topics: 3 to 6 main topics, each 1 to 3 words
            - keyPoints: 3 to 5 key points, each one short sentence
            - difficulty: how hard the document is to read

            Document:
            {{text}}
            """)
    Result<DocSummary> summarise(@V("text") String text);
}
