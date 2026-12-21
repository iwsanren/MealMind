package com.mealmind.controller.auth;

import com.mealmind.dto.auth.CredentialsRequest;
import com.mealmind.dto.auth.TokenResponse;
import com.mealmind.dto.auth.UserResponse;
import com.mealmind.security.CurrentUserId;
import com.mealmind.service.auth.AuthService;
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

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse register(@RequestBody CredentialsRequest request) {
        return authService.register(request);
    }

    @PostMapping("/login")
    public TokenResponse login(@RequestBody CredentialsRequest request) {
        return authService.login(request);
    }

    @GetMapping("/me")
    public UserResponse me(@CurrentUserId Long userId) {
        return authService.currentUser(userId);
    }
}
