package org.example.docmind.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ContentFilteredException;
import org.springframework.ai.chat.client.GuardrailRefusalException;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.core.JacksonException;

import java.util.stream.Collectors;

/**
 * Turns every exception thrown by a controller into a clean JSON {@link ApiError}.
 * The full stack trace goes to the server log only, never to the client.
 * AI errors (bad key, rate limit, busy model) are turned into plain messages by the
 * {@link AiFailureResolver}, so this class never imports provider packages.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final AiFailureResolver aiFailures;

    public GlobalExceptionHandler(AiFailureResolver aiFailures) {
        this.aiFailures = aiFailures;
    }

    // 400: our own checks on user input
    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<ApiError> badRequest(BadRequestException ex, HttpServletRequest req) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage(), req);
    }

    // 400: a @Valid request body failed its checks, e.g. @NotBlank
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> invalidBody(MethodArgumentNotValidException ex, HttpServletRequest req) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> e.getField() + ": " + e.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return build(HttpStatus.BAD_REQUEST, message, req);
    }

    // 400: a checked method parameter, e.g. @RequestParam @NotBlank, failed its checks
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiError> invalidParam(HandlerMethodValidationException ex, HttpServletRequest req) {
        String message = ex.getParameterValidationResults().stream()
                .flatMap(r -> r.getResolvableErrors().stream()
                        .map(e -> r.getMethodParameter().getParameterName() + ": " + e.getDefaultMessage()))
                .collect(Collectors.joining("; "));
        return build(HttpStatus.BAD_REQUEST, message.isBlank() ? "Invalid request parameter" : message, req);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiError> constraintViolation(ConstraintViolationException ex, HttpServletRequest req) {
        return build(HttpStatus.BAD_REQUEST, "Invalid request parameter", req);
    }

    // 400: a required ?param= is missing
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiError> missingParam(MissingServletRequestParameterException ex, HttpServletRequest req) {
        return build(HttpStatus.BAD_REQUEST, "Missing parameter: " + ex.getParameterName(), req);
    }

    // 400: a required upload (multipart part) is missing
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ApiError> missingPart(MissingServletRequestPartException ex, HttpServletRequest req) {
        return build(HttpStatus.BAD_REQUEST, "Missing file: " + ex.getRequestPartName(), req);
    }

    // 413: upload bigger than spring.servlet.multipart.max-file-size (5 MB)
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiError> tooLarge(MaxUploadSizeExceededException ex, HttpServletRequest req) {
        return build(HttpStatus.CONTENT_TOO_LARGE, "File is too large. The limit is 5 MB.", req);
    }

    // 400: a parameter has the wrong type, e.g. ?k=abc where a number is expected
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> wrongType(MethodArgumentTypeMismatchException ex, HttpServletRequest req) {
        return build(HttpStatus.BAD_REQUEST, "Invalid value for parameter: " + ex.getName(), req);
    }

    // 400: the JSON body is missing or broken
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> unreadableBody(HttpMessageNotReadableException ex, HttpServletRequest req) {
        return build(HttpStatus.BAD_REQUEST, "Request body is missing or is not valid JSON", req);
    }

    // 404: no controller or static file matches the URL
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiError> notFound(NoResourceFoundException ex, HttpServletRequest req) {
        return build(HttpStatus.NOT_FOUND, "No endpoint at this path", req);
    }

    // 405: e.g. POST to a GET-only endpoint
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiError> wrongMethod(HttpRequestMethodNotSupportedException ex, HttpServletRequest req) {
        return build(HttpStatus.METHOD_NOT_ALLOWED, "Method " + ex.getMethod() + " is not allowed here", req);
    }

    /** Wrong or broken Content-Type header, e.g. text/plain where JSON is expected. */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiError> wrongContentType(HttpMediaTypeNotSupportedException ex, HttpServletRequest req) {
        return build(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported Content-Type. Send JSON with 'Content-Type: application/json'.", req);
    }

    @ExceptionHandler(NonTransientAiException.class)
    public ResponseEntity<ApiError> nonTransientAi(NonTransientAiException ex, HttpServletRequest req) {
        log.warn("AI call failed on {}: {}", req.getRequestURI(), ex.getMessage());
        return build(HttpStatus.BAD_GATEWAY, "The AI model could not handle the request.", req);
    }

    // 422: the model refused (guardrail) or a safety filter stopped the answer
    @ExceptionHandler(GuardrailRefusalException.class)
    public ResponseEntity<ApiError> refused(GuardrailRefusalException ex, HttpServletRequest req) {
        // A guardrail (phase 13: blocked words) stopped the turn before the model was called.
        log.warn("Guardrail refused on {}: {}", req.getRequestURI(), ex.getRefusal());
        return build(HttpStatus.UNPROCESSABLE_CONTENT, "This request was blocked by a safety rule. Please rephrase it.", req);
    }

    @ExceptionHandler(ContentFilteredException.class)
    public ResponseEntity<ApiError> filtered(ContentFilteredException ex, HttpServletRequest req) {
        log.warn("Answer stopped by a safety filter on {} (finish reason {})", req.getRequestURI(), ex.getFinishReason());
        return build(HttpStatus.UNPROCESSABLE_CONTENT, "The answer was stopped by a safety filter.", req);
    }

    @ExceptionHandler(ModelRefusedException.class)
    public ResponseEntity<ApiError> modelRefused(ModelRefusedException ex, HttpServletRequest req) {
        return build(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage(), req);
    }

    // Anything else: first ask the provider translators (e.g. Gemini SDK errors), else 500.
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> unexpected(Exception ex, HttpServletRequest req) {
        // 502: the model answered, but not with JSON that fits our record (parse failure)
        if (hasCause(ex, JacksonException.class)) {
            log.warn("Could not read the model's JSON on {}: {}", req.getRequestURI(), rootMessage(ex));
            return build(HttpStatus.BAD_GATEWAY, "The model did not return valid structured data. Try again.", req);
        }
        var failure = aiFailures.resolve(ex);
        if (failure.isPresent()) {
            log.warn("AI call failed on {}: {} -> {}", req.getRequestURI(), rootMessage(ex), failure.get().status());
            return build(failure.get().status(), failure.get().message(), req);
        }
        log.error("Unexpected error on {} {}", req.getMethod(), req.getRequestURI(), ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong. Check the server log.", req);
    }

    private static boolean hasCause(Throwable ex, Class<? extends Throwable> type) {
        for (Throwable t = ex; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (type.isInstance(t)) {
                return true;
            }
        }
        return false;
    }

    private static String rootMessage(Throwable ex) {
        Throwable root = ex;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root.getClass().getSimpleName() + ": " + root.getMessage();
    }

    private ResponseEntity<ApiError> build(HttpStatus status, String message, HttpServletRequest req) {
        var body = ApiError.of(status.value(), status.getReasonPhrase(), message, req.getRequestURI());
        return ResponseEntity.status(status).body(body);
    }
}
