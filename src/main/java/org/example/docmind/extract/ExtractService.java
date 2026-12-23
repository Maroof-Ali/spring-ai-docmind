package org.example.docmind.extract;

import org.example.docmind.chat.ModelChoice;
import org.example.docmind.chat.ResilientChat;
import org.example.docmind.common.ModelRefusedException;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ResponseEntity;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.function.Consumer;

/**
 * Phase 4: turn free text into Java records.
 *
 * entity(...) asks Spring AI to:
 * 1. build a JSON schema from the record,
 * 2. with useProviderStructuredOutput(): send it to Gemini's JSON mode (response-mime-type
 *    application/json + response schema), so Gemini must answer with matching JSON,
 * 3. with validateSchema(): check the JSON against the schema and, if it does not fit,
 *    ask the model again (StructuredOutputValidationAdvisor),
 * 4. convert the JSON into the record with Jackson.
 */
@Service
public class ExtractService {

    /** Same settings for every extract call: provider JSON mode + schema check with retry. */
    private static final Consumer<ChatClient.EntityParamSpec> JSON_MODE =
            spec -> spec.useProviderStructuredOutput().validateSchema();

    private static final String SUMMARY_INSTRUCTIONS = """
            Summarise the document below. Use only facts from the document.

            Document:
            ---
            %s
            ---""";

    private static final String SECTIONS_INSTRUCTIONS = """
            The document below has several sections (usually starting with a heading).
            Return one summary per section, in the same order. Use the heading as the title.
            Use only facts from the document.

            Document:
            ---
            %s
            ---""";

    private final ResilientChat resilientChat;

    public ExtractService(ResilientChat resilientChat) {
        this.resilientChat = resilientChat;
    }

    /** One record. Low temperature: we want facts, not creativity. */
    public ResilientChat.Answer<DocSummary> summarise(String text, ModelChoice model) {
        var answer = resilientChat.call(model, 0.0,
                p -> p.user(SUMMARY_INSTRUCTIONS.formatted(text)),
                r -> r.entity(DocSummary.class, JSON_MODE));
        return requireValue(answer);
    }

    /**
     * A list of records. Java erases generic types at runtime (List<DocSummary> becomes just List),
     * so we pass a ParameterizedTypeReference to keep the element type.
     */
    public ResilientChat.Answer<List<DocSummary>> summariseSections(String text, ModelChoice model) {
        var answer = resilientChat.call(model, 0.0,
                p -> p.user(SECTIONS_INSTRUCTIONS.formatted(text)),
                r -> r.entity(new ParameterizedTypeReference<List<DocSummary>>() { }, JSON_MODE));
        return requireValue(answer);
    }

    /**
     * Same as summarise, but also returns the raw ChatResponse: responseEntity(...) gives you
     * both, so you can read token usage and finish reason next to the record.
     */
    public ResponseEntity<ChatResponse, DocSummary> summariseWithMetadata(String text, ModelChoice model) {
        var answer = resilientChat.call(model, 0.0,
                p -> p.user(SUMMARY_INSTRUCTIONS.formatted(text)),
                r -> r.responseEntity(DocSummary.class, JSON_MODE));
        if (answer.value() == null || answer.value().entity() == null) {
            throw new ModelRefusedException("The model returned no summary (it may have been stopped by a safety filter).");
        }
        return answer.value();
    }

    /** Spring AI returns null (no exception) when a safety filter stopped the answer. */
    private static <T> ResilientChat.Answer<T> requireValue(ResilientChat.Answer<T> answer) {
        if (answer.value() == null) {
            throw new ModelRefusedException("The model returned no summary (it may have been stopped by a safety filter).");
        }
        return answer;
    }
}
