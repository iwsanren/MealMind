package com.mealmind.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;

/**
 * Translates exceptions thrown by any @RestController under com.mealmind
 * into a uniform JSON body: {"message": "..."}.
 * NOTE: no basePackages filter here - it must apply globally.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** Business/validation errors -> 400. */
    @ExceptionHandler(MealException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleMealException(MealException e) {
        return Map.of("message", e.getMessage());
    }

    /**
     * A query or path parameter of the wrong type (e.g. limit=abc) is the caller's mistake -> 400, not a server error.
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleBadParameter(MethodArgumentTypeMismatchException e) {
        return Map.of("message", "Invalid value for parameter '" + e.getName() + "'");
    }

    /** A required query parameter is absent -> 400. Its name comes from our own code, not from the caller. */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleMissingParameter(MissingServletRequestParameterException e) {
        return Map.of("message", "Missing required parameter '" + e.getParameterName() + "'");
    }

    /**
     * A missing body, broken JSON or a value of the wrong type -> 400. A fixed message and no log entry: the parser's
     * own text can quote parts of the body, and a body can hold a password.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleUnreadableBody() {
        return Map.of("message", "Request body must be valid JSON");
    }

    /** Not logged in, or wrong login data -> 401. */
    @ExceptionHandler(UnauthorizedException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public Map<String, String> handleUnauthorized(UnauthorizedException e) {
        return Map.of("message", e.getMessage());
    }

    /** The request clashes with something that already exists -> 409. */
    @ExceptionHandler(ConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public Map<String, String> handleConflict(ConflictException e) {
        return Map.of("message", e.getMessage());
    }

    /** Unknown resource -> 404. */
    @ExceptionHandler(NotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, String> handleNotFound(NotFoundException e) {
        return Map.of("message", e.getMessage());
    }

    /** Too many requests of one user -> 429, with the seconds to wait in Retry-After. */
    @ExceptionHandler(RateLimitedException.class)
    public ResponseEntity<Map<String, String>> handleRateLimited(RateLimitedException e) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(e.retryAfterSeconds()))
                .body(Map.of("message", e.getMessage()));
    }

    /** A URL that no controller serves is a 404, not the 500 the catch-all below would turn it into. */
    @ExceptionHandler(NoResourceFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, String> handleUnknownUrl(NoResourceFoundException e) {
        return Map.of("message", "Not found");
    }

    /**
     * Everything else. Requests that Spring MVC itself refuses (unsupported method, unsupported content type, ...) keep
     * their 4xx status and headers such as Allow. The rest is our fault -> 500: the details, which can contain SQL, go
     * to the log and never to the caller.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> handleException(Exception e) {
        if (e instanceof ErrorResponse refused && refused.getStatusCode().is4xxClientError()) {
            HttpStatus status = HttpStatus.resolve(refused.getStatusCode().value());
            return json(refused.getStatusCode(), refused.getHeaders(),
                    status == null ? "Request refused" : status.getReasonPhrase());
        }
        log.error("Unexpected error", e);
        return json(HttpStatus.INTERNAL_SERVER_ERROR, HttpHeaders.EMPTY, "Internal server error");
    }

    /** Always JSON, also when the caller asked for another format: otherwise the error could not be written at all. */
    private static ResponseEntity<Map<String, String>> json(HttpStatusCode status, HttpHeaders headers,
                                                            String message) {
        return ResponseEntity.status(status).headers(headers).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("message", message));
    }
}
