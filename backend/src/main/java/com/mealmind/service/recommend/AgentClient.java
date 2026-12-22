package com.mealmind.service.recommend;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.mealmind.config.AgentProperties;
import com.mealmind.security.ServiceTokens;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Map;

/**
 * HTTP client for ai-service's POST /v1/recommend and its resume endpoint, with hard connect/read timeouts. Every way
 * the call can go wrong (down, slow, 4xx/5xx, unreadable body) becomes one AgentCallException carrying a short
 * machine-readable reason, so the caller can fall back without caring which one it was. Only the exception class is
 * logged, never the payload.
 */
@Component
public class AgentClient {

    private static final Logger log = LoggerFactory.getLogger(AgentClient.class);

    /**
     * What the backend sends: the user's own words plus the context ai-service is deliberately not allowed to
     * store. allowQuestions is TRUE or null; null leaves the field out, so with the switch off the body is exactly what
     * it was before the switch existed.
     */
    public record AgentRequest(
            @JsonProperty("user_message") String userMessage,
            @JsonProperty("session_id") String sessionId,
            @JsonProperty("user_id") Long userId,
            @JsonProperty("source_mode") String sourceMode,
            Map<String, List<String>> slots,
            @JsonProperty("exclude_meal_ids") List<Long> excludeMealIds,
            @JsonProperty("allow_questions") @JsonInclude(JsonInclude.Include.NON_NULL) Boolean allowQuestions) {
    }

    /** The user's answer to a paused run. ai-service checks that the run belongs to this user. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AgentAnswer(
            @JsonProperty("user_id") Long userId,
            String decision,
            @JsonProperty("max_price") BigDecimal maxPrice,
            String note) {
    }

    /** What a paused run wants to know. The only kind so far is relax_budget. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AgentQuestion(
            String type,
            @JsonProperty("current_max_price") BigDecimal currentMaxPrice,
            @JsonProperty("excluded_allergens") List<String> excludedAllergens,
            String message) {

        public AgentQuestion {
            excludedAllergens = excludedAllergens == null ? List.of() : List.copyOf(excludedAllergens);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AgentRecommendation(
            @JsonProperty("meal_id") Long mealId,
            @JsonProperty("meal_name") String mealName,
            String reason,
            @JsonProperty("no_match_reason") String noMatchReason) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AgentOutcome(
            @JsonProperty("trace_id") String traceId,
            String status,
            AgentRecommendation recommendation,
            String error,
            @JsonProperty("thread_id") String threadId,
            AgentQuestion question) {

        public boolean verifiedAnswer() {
            return "SUCCESS".equals(status) && recommendation != null;
        }

        /** Paused with a question we know how to put to the user. */
        public boolean needsBudgetAnswer() {
            return "NEEDS_INPUT".equals(status) && threadId != null && question != null
                    && "relax_budget".equals(question.type()) && question.currentMaxPrice() != null
                    && question.message() != null;
        }
    }

    /** The run is unknown to ai-service (or was cleaned up). */
    public static final String RUN_NOT_FOUND = "AGENT_HTTP_404";
    /** The run has already been answered, or is being answered right now. */
    public static final String RUN_NOT_WAITING = "AGENT_HTTP_409";

    /**
     * reason: AGENT_TIMEOUT, AGENT_UNREACHABLE, AGENT_RATE_LIMITED, AGENT_QUESTIONS_NOT_SUPPORTED, AGENT_HTTP_<status>
     * or AGENT_BAD_RESPONSE.
     */
    public static class AgentCallException extends RuntimeException {
        private final String reason;

        public AgentCallException(String reason, Throwable cause) {
            super(reason, cause);
            this.reason = reason;
        }

        public String reason() {
            return reason;
        }
    }

    private final RestClient restClient;

    public AgentClient(AgentProperties properties, ServiceTokens tokens, RestClient.Builder builder) {
        // HttpURLConnection-based factory: plain HTTP/1.1, which uvicorn handles without surprises.
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.connectTimeoutMs());
        factory.setReadTimeout(properties.readTimeoutMs());
        this.restClient = builder.baseUrl(properties.baseUrl()).requestFactory(factory)
                .defaultHeaders(headers -> headers.setBearerAuth(tokens.forAiService()))
                .build();
    }

    public AgentOutcome recommend(AgentRequest request) {
        return post(request, request.allowQuestions() != null, "/v1/recommend");
    }

    /** Continues a paused run; the reason is RUN_NOT_FOUND or RUN_NOT_WAITING when there is nothing to continue. */
    public AgentOutcome resume(String threadId, AgentAnswer answer) {
        return post(answer, true, "/v1/recommend/{threadId}/resume", threadId);
    }

    private AgentOutcome post(Object body, boolean usesQuestions, String path, Object... pathVariables) {
        AgentOutcome outcome;
        try {
            outcome = restClient.post()
                    .uri(path, pathVariables)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(AgentOutcome.class);
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            log.warn("ai-service call failed: HTTP {}", status);
            // A body it cannot read is a 422 there; its only 400 is "this engine cannot pause".
            if (usesQuestions && status == HttpStatus.BAD_REQUEST.value()) {
                log.warn("mealmind.agent.allow-questions is on, but ai-service cannot pause: "
                        + "set AGENT_ENGINE=langgraph");
                throw new AgentCallException("AGENT_QUESTIONS_NOT_SUPPORTED", e);
            }
            // Its global limit. A reason of its own, because nothing is broken: the service is only busy.
            throw new AgentCallException(status == HttpStatus.TOO_MANY_REQUESTS.value() ? "AGENT_RATE_LIMITED"
                    : "AGENT_HTTP_" + status, e);
        } catch (RestClientException e) {
            String reason = classify(e);
            log.warn("ai-service call failed: {}", reason);
            throw new AgentCallException(reason, e);
        }
        if (outcome == null || outcome.status() == null) {
            throw new AgentCallException("AGENT_BAD_RESPONSE", null);
        }
        return outcome;
    }

    /**
     * AGENT_TIMEOUT only when a connection was made and the answer was too slow (the read timeout). A connect timeout
     * means nobody is listening there (a stopped container shows up this way), so it counts as unreachable. A timeout
     * can surface directly or while the body is read (wrapped as a conversion error), hence the cause-chain walk.
     */
    static String classify(RestClientException error) {
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof SocketTimeoutException timeout) {
                String message = timeout.getMessage();
                boolean connecting = message != null && message.toLowerCase().contains("connect");
                return connecting ? "AGENT_UNREACHABLE" : "AGENT_TIMEOUT";
            }
        }
        return error instanceof ResourceAccessException ? "AGENT_UNREACHABLE" : "AGENT_BAD_RESPONSE";
    }
}
