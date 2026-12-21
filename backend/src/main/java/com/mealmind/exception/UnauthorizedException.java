package com.mealmind.exception;

/** The caller is not logged in, or the login data is wrong. Mapped to HTTP 401 by GlobalExceptionHandler. */
public class UnauthorizedException extends RuntimeException {

    public UnauthorizedException(String message) {
        super(message);
    }
}
