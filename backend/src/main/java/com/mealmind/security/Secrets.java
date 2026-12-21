package com.mealmind.security;

import java.nio.charset.StandardCharsets;

/** The one rule for every secret of this application: at least 32 bytes, or the application does not start. */
final class Secrets {

    /** 256 bits: what HS256 demands of its key (RFC 7518, 3.2), and far beyond guessing for a service token. */
    private static final int MIN_BYTES = 32;

    private Secrets() {
    }

    /** The trimmed value. The error names the variable and never contains the value. */
    static String require(String value, String variable) {
        String secret = value.trim();
        if (secret.getBytes(StandardCharsets.UTF_8).length < MIN_BYTES) {
            throw new IllegalStateException(variable + " is missing or too short: set it to a random value of"
                    + " at least " + MIN_BYTES + " bytes (see docs/security.md)");
        }
        return secret;
    }
}
