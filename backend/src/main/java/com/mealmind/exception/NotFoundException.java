package com.mealmind.exception;

/**
 * The thing asked for does not exist, or belongs to somebody else. Both look the same on purpose: a different answer
 * (such as 403) would confirm that the id exists. Mapped to HTTP 404 by GlobalExceptionHandler; a MealException like
 * every other expected business error, only with its own status.
 */
public class NotFoundException extends MealException {

    public NotFoundException(String message) {
        super(message);
    }
}
