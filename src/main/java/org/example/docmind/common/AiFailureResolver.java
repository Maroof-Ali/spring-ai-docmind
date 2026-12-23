package org.example.docmind.common;

import org.springframework.ai.retry.TransientAiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Asks every {@link AiErrorTranslator} (one per provider) what an exception means.
 * Used by the error handler (to answer the client) and by the retry logic (to decide whether to retry).
 */
@Component
public class AiFailureResolver {

    private final List<AiErrorTranslator> translators;

    public AiFailureResolver(List<AiErrorTranslator> translators) {
        this.translators = translators;
    }

    public Optional<AiFailure> resolve(Throwable error) {
        if (error instanceof LocalRateLimitException) {
            return Optional.of(new AiFailure(HttpStatus.TOO_MANY_REQUESTS, AiFailure.RATE_LIMIT_MESSAGE));
        }
        if (error instanceof TransientAiException) {
            return Optional.of(new AiFailure(HttpStatus.SERVICE_UNAVAILABLE,
                    "The AI model is busy right now. Try again in a moment."));
        }
        return translators.stream()
                .map(t -> t.translate(error))
                .flatMap(Optional::stream)
                .findFirst();
    }

    /**
     * True if the error is temporary (model busy or timeout), so trying again may work.
     * Rate limits (429) and bad keys are not temporary: retrying only wastes quota.
     */
    public boolean isTemporary(Throwable error) {
        return resolve(error)
                .map(f -> f.status() == HttpStatus.SERVICE_UNAVAILABLE || f.status() == HttpStatus.GATEWAY_TIMEOUT)
                .orElse(false);
    }
}
