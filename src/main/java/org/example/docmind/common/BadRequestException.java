package org.example.docmind.common;

/** Throw this for invalid user input. The message is sent to the client, so keep it plain and safe. */
public class BadRequestException extends RuntimeException {

    public BadRequestException(String message) {
        super(message);
    }
}
