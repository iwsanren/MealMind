package com.mealmind.support;

import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Requests as ai-service sends them. The tokens are the fakes from src/test/resources/config/application.yml. */
public final class ServiceCalls {

    public static final String INTERNAL_TOKEN = "test-only-internal-token-not-a-real-secret-0123456789";
    public static final String AI_SERVICE_TOKEN = "test-only-ai-service-token-not-a-real-secret-0123456789";

    private ServiceCalls() {
    }

    /** Use as {@code .with(aiService())}. */
    public static RequestPostProcessor aiService() {
        return request -> {
            request.addHeader("Authorization", "Bearer " + INTERNAL_TOKEN);
            return request;
        };
    }
}
