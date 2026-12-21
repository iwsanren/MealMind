package com.mealmind.dto.auth;

/** Body of register and login. */
public record CredentialsRequest(String email, String password) {

    /** The generated toString() would print the password, and Spring MVC logs request bodies through it at DEBUG. */
    @Override
    public String toString() {
        return "CredentialsRequest[redacted]";
    }
}
