package org.example.docmind.common;

/** The model refused, or a safety filter stopped its answer. Mapped to HTTP 422 with this plain message. */
public class ModelRefusedException extends RuntimeException {

    public ModelRefusedException(String message) {
        super(message);
    }
}
