package org.example.docmind.common;

/** Our own throttle waited too long for a free slot. Shown to the user as HTTP 429. */
public class LocalRateLimitException extends RuntimeException {

    public LocalRateLimitException(String message) {
        super(message);
    }
}
