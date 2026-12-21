package org.example.docmind.common;

import java.time.Instant;

/**
 * The JSON body every endpoint returns when something goes wrong.
 * It holds a plain message only, never a stack trace.
 */
public record ApiError(int status, String error, String message, String path, Instant timestamp) {

    public static ApiError of(int status, String error, String message, String path) {
        return new ApiError(status, error, message, path, Instant.now());
    }
}
