package com.mealmind.service.recommend;

import com.mealmind.config.AgentProperties;
import com.mealmind.security.ServiceTokens;
import com.mealmind.service.recommend.AgentClient.AgentAnswer;
import com.mealmind.service.recommend.AgentClient.AgentCallException;
import com.mealmind.service.recommend.AgentClient.AgentOutcome;
import com.mealmind.service.recommend.AgentClient.AgentQuestion;
import com.mealmind.service.recommend.AgentClient.AgentRequest;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Talks to a throw-away local HTTP server standing in for ai-service: real sockets, real timeouts, no mocks. */
@ExtendWith(OutputCaptureExtension.class)
class AgentClientTest {

    private static final String TOKEN = "fake-ai-service-token-for-unit-tests-0123456789";

    private HttpServer server;
    private String seenAuthorization;
    private String seenPath;

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private AgentClient clientFor(int status, String body, long delayMs, int readTimeoutMs, AtomicReference<String> seenBody)
            throws IOException {
        stop();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/recommend", exchange -> {
            seenAuthorization = exchange.getRequestHeaders().getFirst("Authorization");
            seenPath = exchange.getRequestURI().getRawPath();
            if (seenBody != null) {
                seenBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            }
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            try {
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            } catch (IOException ignored) {
                // the client may already have given up (timeout test)
            } finally {
                exchange.close();
            }
        });
        server.start();
        return clientAt("http://127.0.0.1:" + server.getAddress().getPort(), readTimeoutMs);
    }

    private static AgentClient clientAt(String baseUrl, int readTimeoutMs) {
        ServiceTokens tokens = new ServiceTokens("fake-internal-token-for-unit-tests-0123456789", TOKEN,
                "fake-jwt-secret-for-unit-tests-0123456789", true);
        return new AgentClient(new AgentProperties(true, baseUrl, 500, readTimeoutMs, false), tokens, RestClient.builder());
    }

    private static AgentRequest request() {
        return new AgentRequest("dinner under $15", "sess_1", 7L, "PUBLIC", Map.of("mealTime", List.of("Dinner")), List.of(3L),
                null);
    }

    @Test
    void parsesASuccessfulAnswerAndIgnoresFieldsItDoesNotUse() throws IOException {
        AtomicReference<String> seen = new AtomicReference<>();
        AgentClient client = clientFor(200, """
                {"trace_id":"run_abc","status":"SUCCESS","trace_written":true,"cost_usd":0.002,
                 "recommendation":{"meal_id":4,"meal_name":"Bowl","reason":"Fits.","claims":[{"text":"x"}],"no_match_reason":null}}
                """, 0, 2000, seen);

        AgentOutcome outcome = client.recommend(request());

        assertThat(outcome.verifiedAnswer()).isTrue();
        assertThat(outcome.traceId()).isEqualTo("run_abc");
        assertThat(outcome.recommendation().mealId()).isEqualTo(4L);
        assertThat(outcome.recommendation().reason()).isEqualTo("Fits.");
        // the wire format ai-service expects: snake_case names, the user's own words, the exclusion list
        assertThat(seen.get()).contains("\"user_message\":\"dinner under $15\"", "\"session_id\":\"sess_1\"",
                "\"user_id\":7", "\"source_mode\":\"PUBLIC\"", "\"exclude_meal_ids\":[3]", "\"mealTime\":[\"Dinner\"]");
    }

    @Test
    void withQuestionsOffTheBodyIsExactlyWhatItWasBeforeTheSwitchExisted() throws IOException {
        AtomicReference<String> seen = new AtomicReference<>();
        clientFor(200, "{\"trace_id\":\"r\",\"status\":\"ERROR\"}", 0, 2000, seen).recommend(request());

        assertThat(seen.get()).isEqualTo("{\"slots\":{\"mealTime\":[\"Dinner\"]},\"user_message\":\"dinner under $15\","
                + "\"session_id\":\"sess_1\",\"user_id\":7,\"source_mode\":\"PUBLIC\",\"exclude_meal_ids\":[3]}");
    }

    private static AgentRequest askingRequest() {
        return new AgentRequest("dinner under $3", "sess_1", 7L, "PUBLIC", Map.of(), List.of(), true);
    }

    @Test
    void withQuestionsOnTheFieldIsSentAndAQuestionIsRead() throws IOException {
        AtomicReference<String> seen = new AtomicReference<>();
        AgentOutcome outcome = clientFor(200, """
                {"trace_id":"run_1","status":"NEEDS_INPUT","recommendation":null,"thread_id":"run_1",
                 "question":{"type":"relax_budget","current_max_price":3.0,"excluded_allergens":["milk"],
                             "allergens_can_be_relaxed":false,"message":"Raise it?","answer_with":{}}}
                """, 0, 2000, seen).recommend(askingRequest());

        assertThat(seen.get()).contains("\"allow_questions\":true");
        assertThat(outcome.needsBudgetAnswer()).isTrue();
        assertThat(outcome.verifiedAnswer()).isFalse();
        assertThat(outcome.threadId()).isEqualTo("run_1");
        assertThat(outcome.question().currentMaxPrice()).isEqualByComparingTo("3");
        assertThat(outcome.question().excludedAllergens()).containsExactly("milk");
        assertThat(outcome.question().message()).isEqualTo("Raise it?");
    }

    @Test
    void aQuestionThatCannotBePutToTheUserIsNotAQuestion() {
        AgentQuestion good = new AgentQuestion("relax_budget", new BigDecimal("3"), null, "Raise it?");
        assertThat(new AgentOutcome("r", "NEEDS_INPUT", null, null, "r", good).needsBudgetAnswer()).isTrue();
        assertThat(good.excludedAllergens()).isEmpty();

        assertThat(List.of(
                new AgentOutcome("r", "SUCCESS", null, null, "r", good),
                new AgentOutcome("r", "NEEDS_INPUT", null, null, null, good),
                new AgentOutcome("r", "NEEDS_INPUT", null, null, "r", null),
                new AgentOutcome("r", "NEEDS_INPUT", null, null, "r",
                        new AgentQuestion("pick_a_color", new BigDecimal("3"), null, "Red?")),
                new AgentOutcome("r", "NEEDS_INPUT", null, null, "r",
                        new AgentQuestion("relax_budget", null, null, "Raise it?")),
                new AgentOutcome("r", "NEEDS_INPUT", null, null, "r",
                        new AgentQuestion("relax_budget", new BigDecimal("3"), null, null))))
                .noneMatch(AgentOutcome::needsBudgetAnswer);
    }

    @Test
    void anEngineThatCannotPauseHasItsOwnReasonAndTheLogSaysWhatToSet(CapturedOutput output) throws IOException {
        String body = "{\"detail\":\"allow_questions needs AGENT_ENGINE=langgraph\"}";
        assertThatThrownBy(() -> clientFor(400, body, 0, 2000, null).recommend(askingRequest()))
                .isInstanceOfSatisfying(AgentCallException.class,
                        e -> assertThat(e.reason()).isEqualTo("AGENT_QUESTIONS_NOT_SUPPORTED"));
        assertThat(output.getAll()).contains("set AGENT_ENGINE=langgraph");
        // without the switch a 400 means something else and keeps its plain reason
        assertThatThrownBy(() -> clientFor(400, "{}", 0, 2000, null).recommend(request()))
                .isInstanceOfSatisfying(AgentCallException.class, e -> assertThat(e.reason()).isEqualTo("AGENT_HTTP_400"));
    }

    @Test
    void anAnswerGoesToTheRunItBelongsTo() throws IOException {
        AtomicReference<String> seen = new AtomicReference<>();
        AgentClient client = clientFor(200, "{\"trace_id\":\"run_1\",\"status\":\"SUCCESS\",\"recommendation\":{\"meal_id\":null}}",
                0, 2000, seen);

        assertThat(client.resume("run_1", new AgentAnswer(7L, "raise_budget", new BigDecimal("12"), "ok"))
                .verifiedAnswer()).isTrue();
        assertThat(seenPath).isEqualTo("/v1/recommend/run_1/resume");
        assertThat(seen.get()).isEqualTo(
                "{\"decision\":\"raise_budget\",\"note\":\"ok\",\"user_id\":7,\"max_price\":12}");

        client.resume("a/../b", new AgentAnswer(7L, "decline", null, null));
        assertThat(seenPath).isEqualTo("/v1/recommend/a%2F..%2Fb/resume");     // an id cannot change the path
        assertThat(seen.get()).isEqualTo("{\"decision\":\"decline\",\"user_id\":7}");
    }

    @Test
    void aRunThatIsGoneOrAlreadyAnsweredHasAReasonTheCallerCanRecognise() {
        AgentAnswer decline = new AgentAnswer(7L, "decline", null, null);
        assertThatThrownBy(() -> clientFor(404, "{}", 0, 2000, null).resume("run_1", decline))
                .isInstanceOfSatisfying(AgentCallException.class,
                        e -> assertThat(e.reason()).isEqualTo(AgentClient.RUN_NOT_FOUND));
        assertThatThrownBy(() -> clientFor(409, "{}", 0, 2000, null).resume("run_1", decline))
                .isInstanceOfSatisfying(AgentCallException.class,
                        e -> assertThat(e.reason()).isEqualTo(AgentClient.RUN_NOT_WAITING));
    }

    @Test
    void aNonSuccessStatusIsReturnedAsIsForTheCallerToDecide() throws IOException {
        AgentOutcome outcome = clientFor(200, "{\"trace_id\":\"r\",\"status\":\"UNVERIFIED\",\"recommendation\":null}", 0, 2000, null)
                .recommend(request());
        assertThat(outcome.verifiedAnswer()).isFalse();
        assertThat(outcome.status()).isEqualTo("UNVERIFIED");
    }

    @Test
    void aServerErrorBecomesAnHttpReason() throws IOException {
        assertThatThrownBy(() -> clientFor(503, "{\"detail\":\"OPENAI_API_KEY is not configured\"}", 0, 2000, null).recommend(request()))
                .isInstanceOfSatisfying(AgentCallException.class, e -> assertThat(e.reason()).isEqualTo("AGENT_HTTP_503"));
    }

    @Test
    void theServiceTokenIsSentAndARefusalStaysVisibleWithoutTheToken(CapturedOutput output) throws IOException {
        LoggingSystem logging = LoggingSystem.get(getClass().getClassLoader());
        logging.setLogLevel("org.springframework.web.client", LogLevel.TRACE);
        try {
            assertThatThrownBy(() -> clientFor(401, "{\"detail\":\"Authentication required\"}", 0, 2000, null)
                    .recommend(request()))
                    .isInstanceOfSatisfying(AgentCallException.class,
                            e -> assertThat(e.reason()).isEqualTo("AGENT_HTTP_401"));
        } finally {
            logging.setLogLevel("org.springframework.web.client", null);
        }
        assertThat(seenAuthorization).isEqualTo("Bearer " + TOKEN);
        assertThat(output.getAll()).contains("ai-service call failed: HTTP 401");
        assertThat(output.getAll().contains(TOKEN)).as("token in log").isFalse();
    }

    @Test
    void theGlobalLimitOfAiServiceHasItsOwnReason() {
        assertThatThrownBy(() -> clientFor(429, "{\"detail\":\"Too many requests\"}", 0, 2000, null).recommend(request()))
                .isInstanceOfSatisfying(AgentCallException.class,
                        e -> assertThat(e.reason()).isEqualTo("AGENT_RATE_LIMITED"));
    }

    @Test
    void aSlowServerTimesOut() throws IOException {
        assertThatThrownBy(() -> clientFor(200, "{}", 1500, 300, null).recommend(request()))
                .isInstanceOfSatisfying(AgentCallException.class, e -> assertThat(e.reason()).isEqualTo("AGENT_TIMEOUT"));
    }

    @Test
    void aServerThatIsNotThereIsUnreachable() throws IOException {
        int freePort;
        try (ServerSocket socket = new ServerSocket(0)) {
            freePort = socket.getLocalPort();
        }
        assertThatThrownBy(() -> clientAt("http://127.0.0.1:" + freePort, 500).recommend(request()))
                .isInstanceOfSatisfying(AgentCallException.class, e -> assertThat(e.reason()).isEqualTo("AGENT_UNREACHABLE"));
    }

    @Test
    void anUnreadableBodyIsABadResponse() throws IOException {
        assertThatThrownBy(() -> clientFor(200, "this is not json", 0, 2000, null).recommend(request()))
                .isInstanceOfSatisfying(AgentCallException.class, e -> assertThat(e.reason()).isEqualTo("AGENT_BAD_RESPONSE"));
        assertThatThrownBy(() -> clientFor(200, "{\"no_status\":true}", 0, 2000, null).recommend(request()))
                .isInstanceOfSatisfying(AgentCallException.class, e -> assertThat(e.reason()).isEqualTo("AGENT_BAD_RESPONSE"));
    }

    @Test
    void classifiesTimeoutsByWhetherAConnectionWasMade() {
        var readTimeout = new org.springframework.web.client.ResourceAccessException("I/O error",
                new java.net.SocketTimeoutException("Read timed out"));
        var connectTimeout = new org.springframework.web.client.ResourceAccessException("I/O error",
                new java.net.SocketTimeoutException("Connect timed out"));
        var wrappedWhileReadingBody = new org.springframework.web.client.RestClientException("Error while extracting response",
                new RuntimeException("I/O error while reading input message", new java.net.SocketTimeoutException("Read timed out")));

        assertThat(AgentClient.classify(readTimeout)).isEqualTo("AGENT_TIMEOUT");
        assertThat(AgentClient.classify(wrappedWhileReadingBody)).isEqualTo("AGENT_TIMEOUT");
        assertThat(AgentClient.classify(connectTimeout)).isEqualTo("AGENT_UNREACHABLE");
    }

    @Test
    void aBodyThatIsJsonNullIsABadResponse() throws IOException {
        assertThatThrownBy(() -> clientFor(200, "null", 0, 2000, null).recommend(request()))
                .isInstanceOfSatisfying(AgentCallException.class,
                        e -> assertThat(e.reason()).isEqualTo("AGENT_BAD_RESPONSE"));
    }

    @Test
    void aTimeoutWithoutAMessageIsAReadTimeoutAndOtherErrorsAreClassifiedByTheirType() {
        var noMessage = new org.springframework.web.client.ResourceAccessException("I/O error",
                new java.net.SocketTimeoutException());
        var refused = new org.springframework.web.client.ResourceAccessException("I/O error",
                new java.net.ConnectException("Connection refused"));
        var garbage = new org.springframework.web.client.RestClientException("Error while extracting response");

        assertThat(AgentClient.classify(noMessage)).isEqualTo("AGENT_TIMEOUT");
        assertThat(AgentClient.classify(refused)).isEqualTo("AGENT_UNREACHABLE");
        assertThat(AgentClient.classify(garbage)).isEqualTo("AGENT_BAD_RESPONSE");
    }

    @Test
    void anExceptionThatIsItsOwnCauseDoesNotSendTheClassifierIntoALoop() {
        var selfCaused = new org.springframework.web.client.RestClientException("odd") {
            @Override
            public synchronized Throwable getCause() {
                return this;
            }
        };

        assertThat(AgentClient.classify(selfCaused)).isEqualTo("AGENT_BAD_RESPONSE");
    }
}
