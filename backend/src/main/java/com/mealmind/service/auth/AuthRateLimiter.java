package com.mealmind.service.auth;

import com.mealmind.service.ratelimit.TokenBuckets;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.function.LongSupplier;

/**
 * How often one address may try to log in or create an account. It slows down guessing passwords and piling up accounts
 * (every account brings its own daily AI budget).
 *
 * By address and not by email: a limit per email would let anybody lock somebody else out with wrong passwords. Every
 * attempt counts, also a successful one, so the limit tells nothing about whether a password was right.
 */
@Component
public final class AuthRateLimiter {

    private final TokenBuckets<String> logins;
    private final TokenBuckets<String> registrations;

    @Autowired
    public AuthRateLimiter(@Value("${mealmind.auth-limits.login-per-hour}") int loginPerHour,
                           @Value("${mealmind.auth-limits.login-burst}") int loginBurst,
                           @Value("${mealmind.auth-limits.register-per-hour}") int registerPerHour,
                           @Value("${mealmind.auth-limits.register-burst}") int registerBurst) {
        this(loginPerHour, loginBurst, registerPerHour, registerBurst, System::nanoTime);
    }

    AuthRateLimiter(int loginPerHour, int loginBurst, int registerPerHour, int registerBurst, LongSupplier clock) {
        if (loginPerHour < 1 || loginBurst < 1 || registerPerHour < 1 || registerBurst < 1) {
            throw new IllegalStateException("All mealmind.auth-limits (MEALMIND_LOGIN_* and MEALMIND_REGISTER_*)"
                    + " must be at least 1");
        }
        this.logins = new TokenBuckets<>(loginBurst, Duration.ofHours(1).dividedBy(loginPerHour), clock);
        this.registrations = new TokenBuckets<>(registerBurst, Duration.ofHours(1).dividedBy(registerPerHour), clock);
    }

    public void checkLogin(String address) {
        logins.check(address);
    }

    public void checkRegistration(String address) {
        registrations.check(address);
    }
}
