package org.example.docmind.config;

import com.google.genai.errors.ApiException;
import com.google.genai.errors.GenAiIOException;
import org.example.docmind.common.AiErrorTranslator;
import org.example.docmind.common.AiFailure;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Maps errors from the Google Gemini SDK to plain messages.
 *
 * Spring AI's Gemini model wraps SDK errors like this:
 * {@code RuntimeException("Failed to generate content", ApiException)}, so we walk the cause chain.
 */
@Component
public class GeminiErrorTranslator implements AiErrorTranslator {

    @Override
    public Optional<AiFailure> translate(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof ApiException api) {
                return Optional.of(fromApiError(api.code(), String.valueOf(api.message())));
            }
            if (t instanceof GenAiIOException) {
                return Optional.of(new AiFailure(HttpStatus.GATEWAY_TIMEOUT,
                        "Could not reach Gemini (network problem or timeout). Try again."));
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return Optional.empty();
    }

    // Package-private so the unit test can check each status code.
    AiFailure fromApiError(int code, String message) {
        boolean keyProblem = code == 401 || code == 403
                || (code == 400 && message.toLowerCase().contains("api key"));
        if (keyProblem) {
            return new AiFailure(HttpStatus.BAD_GATEWAY,
                    "Gemini rejected the API key. Check that GEMINI_API_KEY is set and valid.");
        }
        return switch (code) {
            case 429 -> new AiFailure(HttpStatus.TOO_MANY_REQUESTS, AiFailure.RATE_LIMIT_MESSAGE);
            case 404 -> new AiFailure(HttpStatus.BAD_GATEWAY,
                    "Gemini model not found. Check spring.ai.google.genai.chat.model.");
            case 500, 503 -> new AiFailure(HttpStatus.SERVICE_UNAVAILABLE,
                    "Gemini is busy right now. Try again in a moment.");
            case 504 -> new AiFailure(HttpStatus.GATEWAY_TIMEOUT, "Gemini took too long to answer. Try again.");
            default -> new AiFailure(HttpStatus.BAD_GATEWAY, "Gemini could not handle the request (HTTP " + code + ").");
        };
    }
}
