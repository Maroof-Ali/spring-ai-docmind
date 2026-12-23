package org.example.docmind.lc4j;

import dev.langchain4j.exception.AuthenticationException;
import dev.langchain4j.exception.LangChain4jException;
import dev.langchain4j.exception.RateLimitException;
import dev.langchain4j.exception.RetriableException;
import dev.langchain4j.exception.TimeoutException;
import dev.langchain4j.service.output.OutputParsingException;
import jakarta.servlet.http.HttpServletRequest;
import org.example.docmind.common.AiFailure;
import org.example.docmind.common.ApiError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Phase 17: LangChain4j has its own exception types. Map them to the same clean JSON errors as
 * the rest of DocMind. Only for the lc4j controller, and before the global handler.
 */
@RestControllerAdvice(assignableTypes = Lc4jController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class Lc4jExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(Lc4jExceptionHandler.class);

    @ExceptionHandler(RateLimitException.class)
    ResponseEntity<ApiError> rateLimit(RateLimitException ex, HttpServletRequest req) {
        return build(HttpStatus.TOO_MANY_REQUESTS, AiFailure.RATE_LIMIT_MESSAGE, req, ex);
    }

    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<ApiError> auth(AuthenticationException ex, HttpServletRequest req) {
        return build(HttpStatus.BAD_GATEWAY, "The Gemini API key was rejected. Check GEMINI_API_KEY.", req, ex);
    }

    @ExceptionHandler({TimeoutException.class, RetriableException.class})
    ResponseEntity<ApiError> busy(LangChain4jException ex, HttpServletRequest req) {
        return build(HttpStatus.SERVICE_UNAVAILABLE, "The AI model is busy or slow right now. Try again in a minute.", req, ex);
    }

    @ExceptionHandler(OutputParsingException.class)
    ResponseEntity<ApiError> parse(OutputParsingException ex, HttpServletRequest req) {
        return build(HttpStatus.BAD_GATEWAY, "The model did not return valid structured data. Try again.", req, ex);
    }

    @ExceptionHandler(LangChain4jException.class)
    ResponseEntity<ApiError> other(LangChain4jException ex, HttpServletRequest req) {
        return build(HttpStatus.BAD_GATEWAY, "The AI model could not handle the request.", req, ex);
    }

    private static ResponseEntity<ApiError> build(HttpStatus status, String message, HttpServletRequest req, Exception ex) {
        // Log the type and message only: LangChain4j messages can include the request URL, never the key.
        log.warn("LangChain4j call failed on {}: {}", req.getRequestURI(), ex.getClass().getSimpleName());
        return ResponseEntity.status(status)
                .body(ApiError.of(status.value(), status.getReasonPhrase(), message, req.getRequestURI()));
    }
}
