package org.example.docmind.common;

import org.springframework.http.HttpStatus;

/**
 * A provider-neutral description of a failed AI call: which HTTP status to send
 * back and a plain message for the client.
 */
public record AiFailure(HttpStatus status, String message) {

    public static final String RATE_LIMIT_MESSAGE = "Free tier limit reached, wait a minute or try tomorrow";
}
