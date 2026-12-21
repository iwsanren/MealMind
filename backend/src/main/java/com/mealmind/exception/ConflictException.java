package com.mealmind.exception;

/** The request clashes with existing data, e.g. a taken email. Mapped to HTTP 409 by GlobalExceptionHandler. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
