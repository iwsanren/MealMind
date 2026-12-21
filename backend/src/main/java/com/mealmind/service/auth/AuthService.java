package com.mealmind.service.auth;

import com.mealmind.dto.auth.CredentialsRequest;
import com.mealmind.dto.auth.TokenResponse;
import com.mealmind.dto.auth.UserResponse;
import com.mealmind.entity.AppUserRow;
import com.mealmind.exception.ConflictException;
import com.mealmind.exception.MealException;
import com.mealmind.exception.UnauthorizedException;
import com.mealmind.mapper.AppUserMapper;
import com.mealmind.security.AccessTokenService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

/** Registration, login and "who am I". Nothing in here logs an email, a password, a hash or a token. */
@Service
public class AuthService {

    static final int MIN_PASSWORD_CHARS = 10;
    /** BCrypt only looks at the first 72 bytes, so a longer password would be silently cut off. */
    static final int MAX_PASSWORD_BYTES = 72;
    private static final int MAX_EMAIL_CHARS = 254;
    /** Only a typo check; whether an address exists can only be proven by sending mail to it. */
    private static final Pattern EMAIL = Pattern.compile("[^\\s@]+@[^\\s@.]+(\\.[^\\s@.]+)+");

    private final AppUserMapper appUserMapper;
    private final PasswordEncoder passwordEncoder;
    private final AccessTokenService accessTokenService;
    private final String unknownUserHash;

    public AuthService(AppUserMapper appUserMapper, PasswordEncoder passwordEncoder,
                       AccessTokenService accessTokenService) {
        this.appUserMapper = appUserMapper;
        this.passwordEncoder = passwordEncoder;
        this.accessTokenService = accessTokenService;
        this.unknownUserHash = passwordEncoder.encode("compared-when-there-is-no-such-user");
    }

    public UserResponse register(CredentialsRequest request) {
        String email = normalize(request.email());
        validate(email, request.password());

        AppUserRow row = new AppUserRow();
        row.setEmail(email);
        row.setPasswordHash(passwordEncoder.encode(request.password()));
        try {
            appUserMapper.create(row);
        } catch (DuplicateKeyException e) {
            // The unique key decides, not a lookup beforehand: two registrations at the same moment cannot both win.
            throw new ConflictException("This email is already registered");
        }
        return new UserResponse(row.getId(), row.getEmail());
    }

    /**
     * An unknown email, a wrong password and a legacy account without a password give the same answer after the same
     * amount of BCrypt work, so neither the text nor the response time tells whether an email is registered.
     */
    public TokenResponse login(CredentialsRequest request) {
        if (request.email() == null || request.password() == null) {
            throw new MealException("email and password are required");
        }
        AppUserRow user = appUserMapper.findByEmail(normalize(request.email()));
        boolean canLogIn = user != null && user.getPasswordHash() != null;
        boolean matches = passwordEncoder.matches(request.password(),
                canLogIn ? user.getPasswordHash() : unknownUserHash);
        if (!canLogIn || !matches) {
            throw new UnauthorizedException("Email or password is incorrect");
        }
        return new TokenResponse(accessTokenService.issue(user.getId()), "Bearer",
                AccessTokenService.LIFETIME.toSeconds());
    }

    /** A valid token can outlive its account; then the caller is treated as not logged in. */
    public UserResponse currentUser(Long userId) {
        AppUserRow user = appUserMapper.findById(userId);
        if (user == null) {
            throw new UnauthorizedException("Authentication required");
        }
        return new UserResponse(user.getId(), user.getEmail());
    }

    private static String normalize(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private static void validate(String email, String password) {
        // Length first, so the pattern never runs on a huge input.
        if (email.length() > MAX_EMAIL_CHARS || !EMAIL.matcher(email).matches()) {
            throw new MealException("A valid email address is required");
        }
        if (password == null || password.length() < MIN_PASSWORD_CHARS) {
            throw new MealException("password must have at least " + MIN_PASSWORD_CHARS + " characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new MealException("password must be at most " + MAX_PASSWORD_BYTES + " bytes long");
        }
    }
}
