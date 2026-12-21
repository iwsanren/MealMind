package com.mealmind.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Recognises ai-service by its token. It only says who is calling; the rule that a caller is required stays in
 * SecurityConfig, which also writes the 401. Not a bean: Spring Boot would run it for every URL then.
 */
final class InternalTokenFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(InternalTokenFilter.class);
    private static final String SCHEME = "Bearer ";

    private final ServiceTokens tokens;

    InternalTokenFilter(ServiceTokens tokens) {
        this.tokens = tokens;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.regionMatches(true, 0, SCHEME, 0, SCHEME.length())
                && tokens.isInternalToken(header.substring(SCHEME.length()).trim())) {
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(new PreAuthenticatedAuthenticationToken("ai-service", null,
                    AuthorityUtils.NO_AUTHORITIES));
            SecurityContextHolder.setContext(context);
        } else {
            // Neither the header nor the URL: both are chosen by the caller.
            log.warn("Refused a call to the internal API: missing or wrong service token");
        }
        chain.doFilter(request, response);
    }
}
