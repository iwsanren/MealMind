package com.mealmind.dto.auth;

/** Answer to a successful login. expiresIn is in seconds. */
public record TokenResponse(String accessToken, String tokenType, long expiresIn) {

    /** The generated toString() would print the token, and Spring MVC logs response bodies through it at DEBUG. */
    @Override
    public String toString() {
        return "TokenResponse[redacted]";
    }
}
