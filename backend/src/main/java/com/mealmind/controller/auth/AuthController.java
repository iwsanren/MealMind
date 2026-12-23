package com.mealmind.controller.auth;

import com.mealmind.dto.auth.CredentialsRequest;
import com.mealmind.dto.auth.TokenResponse;
import com.mealmind.dto.auth.UserResponse;
import com.mealmind.security.CurrentUserId;
import com.mealmind.service.auth.AuthRateLimiter;
import com.mealmind.service.auth.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Registration and login. See docs/security.md for the whole flow. */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final AuthRateLimiter rateLimiter;

    public AuthController(AuthService authService, AuthRateLimiter rateLimiter) {
        this.authService = authService;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse register(@RequestBody CredentialsRequest request, HttpServletRequest http) {
        rateLimiter.checkRegistration(http.getRemoteAddr());
        return authService.register(request);
    }

    @PostMapping("/login")
    public TokenResponse login(@RequestBody CredentialsRequest request, HttpServletRequest http) {
        // Before the password check: BCrypt is slow on purpose, so unlimited attempts would also keep the CPU busy.
        rateLimiter.checkLogin(http.getRemoteAddr());
        return authService.login(request);
    }

    @GetMapping("/me")
    public UserResponse me(@CurrentUserId Long userId) {
        return authService.currentUser(userId);
    }
}
