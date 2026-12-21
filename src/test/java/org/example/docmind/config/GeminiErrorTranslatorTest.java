package org.example.docmind.config;

import com.google.genai.errors.ClientException;
import com.google.genai.errors.ServerException;
import org.example.docmind.common.AiFailure;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

/** Checks that Gemini SDK errors become clear messages. No call to Gemini. */
class GeminiErrorTranslatorTest {

    private final GeminiErrorTranslator translator = new GeminiErrorTranslator();

    /** Spring AI wraps SDK errors like this, so the test does the same. */
    private AiFailure translateWrapped(Exception sdkError) {
        var wrapped = new RuntimeException("Failed to generate content", sdkError);
        return translator.translate(wrapped).orElseThrow();
    }

    @Test
    void rateLimitBecomes429WithFreeTierMessage() {
        var failure = translateWrapped(new ClientException(429, "RESOURCE_EXHAUSTED", "Quota exceeded"));
        assertThat(failure.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(failure.message()).isEqualTo(AiFailure.RATE_LIMIT_MESSAGE);
    }

    @Test
    void invalidKeyIsReportedAsKeyProblem() {
        var failure = translateWrapped(new ClientException(400, "INVALID_ARGUMENT", "API key not valid. Please pass a valid API key."));
        assertThat(failure.status()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(failure.message()).contains("API key");
    }

    @Test
    void busyModelBecomes503() {
        var failure = translateWrapped(new ServerException(503, "UNAVAILABLE", "The model is overloaded"));
        assertThat(failure.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void unknownModelIsExplained() {
        var failure = translateWrapped(new ClientException(404, "NOT_FOUND", "models/x is not found"));
        assertThat(failure.message()).contains("spring.ai.google.genai.chat.model");
    }

    @Test
    void otherErrorsAreIgnored() {
        assertThat(translator.translate(new IllegalStateException("not an AI error"))).isEmpty();
    }
}
