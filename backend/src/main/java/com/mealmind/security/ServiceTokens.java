package com.mealmind.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The two tokens the services identify themselves with: ai-service sends the internal token to /internal/**, and this
 * backend sends the other one to ai-service. Created at startup, so a missing or weak token stops the application.
 */
@Component
public final class ServiceTokens {

    private final byte[] internalToken;
    private final String aiServiceToken;

    /** The token for ai-service is only needed when ai-service is called at all (mealmind.agent.enabled). */
    public ServiceTokens(@Value("${mealmind.auth.internal-token:}") String internalToken,
                         @Value("${mealmind.auth.ai-service-token:}") String aiServiceToken,
                         @Value("${mealmind.auth.jwt-secret:}") String jwtSecret,
                         @Value("${mealmind.agent.enabled:false}") boolean agentEnabled) {
        String internal = Secrets.require(internalToken, "MEALMIND_INTERNAL_TOKEN");
        String aiService = agentEnabled ? Secrets.require(aiServiceToken, "MEALMIND_AI_SERVICE_TOKEN")
                : aiServiceToken.trim();
        requireDifferent(List.of(internal, aiService, jwtSecret.trim()));
        this.internalToken = internal.getBytes(StandardCharsets.UTF_8);
        this.aiServiceToken = aiService;
    }

    /** One value for several jobs would let whoever learns it do all of them, for example issue login tokens. */
    private static void requireDifferent(List<String> secrets) {
        Set<String> seen = new HashSet<>();
        for (String secret : secrets) {
            if (!seen.add(secret)) {
                throw new IllegalStateException("MEALMIND_JWT_SECRET, MEALMIND_INTERNAL_TOKEN and"
                        + " MEALMIND_AI_SERVICE_TOKEN must be different values (see docs/security.md)");
            }
        }
    }

    /** Takes the same time wherever the first difference is, so the answer time does not help guessing. */
    boolean isInternalToken(String presented) {
        return MessageDigest.isEqual(internalToken, presented.getBytes(StandardCharsets.UTF_8));
    }

    /** What ai-service expects from us; empty when the agent is switched off and no token is configured. */
    public String forAiService() {
        return aiServiceToken;
    }
}
