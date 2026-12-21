package com.mealmind.dto.auth;

/** What the outside may know about an account: never the password hash. */
public record UserResponse(Long id, String email) {
}
