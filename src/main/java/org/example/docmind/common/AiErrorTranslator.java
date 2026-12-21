package org.example.docmind.common;

import java.util.Optional;

/**
 * Turns a provider-specific exception (for example from the Gemini SDK) into an {@link AiFailure}.
 * Each provider has its own implementation in {@code config/}, so this package never imports
 * provider classes. Return empty if the exception is not one this translator knows.
 */
public interface AiErrorTranslator {

    Optional<AiFailure> translate(Throwable error);
}
