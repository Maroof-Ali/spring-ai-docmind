package org.example.docmind.extract;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.List;

/**
 * The structured summary the model must return. Spring AI turns this record into a JSON schema
 * and sends it to Gemini, which then answers with JSON that fits it.
 * The descriptions become part of the schema, so they guide the model.
 */
public record DocSummary(
        @JsonPropertyDescription("A short title for the document, at most 10 words")
        String title,
        @JsonPropertyDescription("3 to 6 main topics, each 1 to 3 words")
        List<String> topics,
        @JsonPropertyDescription("3 to 5 key points, each one short sentence taken from the text")
        List<String> keyPoints,
        @JsonPropertyDescription("How hard the document is to read")
        Level difficulty) {
}
