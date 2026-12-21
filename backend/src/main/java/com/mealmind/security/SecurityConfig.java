package com.mealmind.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.firewall.HttpStatusRequestRejectedHandler;
import org.springframework.security.web.firewall.RequestRejectedHandler;

/**
 * Who may call what. Two separate filter chains for two kinds of callers: ai-service with its service token on
 * /internal/**, and people with a login token everywhere else. Neither token works in the other chain.
 * Outside /internal/** everything needs a login unless it is listed here as public, so a new endpoint that nobody
 * thought about is closed, not open.
 */
@Configuration
@EnableWebSecurity
@Import({JwtConfig.class, ServiceTokens.class})
public class SecurityConfig {

    /** Only for ai-service. First in order: the chain below matches every URL. */
    @Bean
    @Order(1)
    SecurityFilterChain internalSecurity(HttpSecurity http, ServiceTokens tokens) throws Exception {
        return http
                .securityMatcher("/internal/**")
                .csrf(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new InternalTokenFilter(tokens), AuthorizationFilter.class)
                .authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
                .exceptionHandling(handling -> handling.authenticationEntryPoint(unauthorizedJson()))
                .build();
    }

    /**
     * No server-side session, and CSRF protection is off: a CSRF attack relies on credentials the browser attaches by
     * itself (cookies). The token travels in an Authorization header that only our own script adds.
     */
    @Bean
    @Order(2)
    SecurityFilterChain apiSecurity(HttpSecurity http) throws Exception {
        AuthenticationEntryPoint unauthorized = unauthorizedJson();
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/meals/public", "/api/v1/slot-options",
                                "/api/v1/evaluations", "/api/v1/evaluations/**").permitAll()
                        // The static start page, and the page Spring Boot forwards errors to.
                        .requestMatchers("/", "/index.html", "/error").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(server -> server
                        .jwt(jwt -> { })
                        .authenticationEntryPoint(unauthorized))
                .exceptionHandling(handling -> handling.authenticationEntryPoint(unauthorized))
                .build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * Spring Security's firewall refuses suspicious URLs (such as ones with "/../") before any controller sees them.
     * They stay refused, but as the 404 this API gives for every URL it does not serve, not the default 400.
     */
    @Bean
    RequestRejectedHandler requestRejectedHandler() {
        return new HttpStatusRequestRejectedHandler(HttpStatus.NOT_FOUND.value());
    }

    /**
     * The same {"message": ...} body as GlobalExceptionHandler, which cannot help here: these requests are rejected
     * before they reach a controller. The reason (expired, bad signature, ...) is deliberately not told.
     */
    private static AuthenticationEntryPoint unauthorizedJson() {
        return (request, response, exception) -> {
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write("{\"message\":\"Authentication required\"}");
        };
    }
}
