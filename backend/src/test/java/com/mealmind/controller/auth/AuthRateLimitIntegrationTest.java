package com.mealmind.controller.auth;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The limits per address with the setting for a reverse proxy. A real Tomcat, because it is Tomcat that turns the
 * X-Forwarded-For header of the proxy into the client address. Nothing is stored: no request here can succeed.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.forward-headers-strategy=native",
        "mealmind.auth-limits.login-burst=2", "mealmind.auth-limits.login-per-hour=1",
        "mealmind.auth-limits.register-burst=1", "mealmind.auth-limits.register-per-hour=1"
})
class AuthRateLimitIntegrationTest {

    @LocalServerPort
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<String> send(String path, String forwardedFor) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/auth/" + path))
                .header("Content-Type", "application/json").header("X-Forwarded-For", forwardedFor)
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"email\":\"nobody-here@example.com\",\"password\":\"short\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void loginsOfOneAddressAreLimitedAndTheOthersAreNot() throws Exception {
        assertThat(send("login", "203.0.113.1").statusCode()).isEqualTo(401);
        assertThat(send("login", "203.0.113.1").statusCode()).isEqualTo(401);

        HttpResponse<String> refused = send("login", "203.0.113.1");
        assertThat(refused.statusCode()).isEqualTo(429);
        assertThat(refused.headers().firstValue("Retry-After")).isPresent();
        assertThat(refused.body()).contains("Too many requests");

        // What a client writes into the header itself stays on the left; the proxy's own entry on the right counts.
        assertThat(send("login", "6.6.6.6, 203.0.113.1").statusCode()).isEqualTo(429);
        assertThat(send("login", "203.0.113.2").statusCode()).isEqualTo(401);
    }

    @Test
    void newAccountsOfOneAddressAreLimited() throws Exception {
        assertThat(send("register", "203.0.113.3").statusCode()).isEqualTo(400);
        assertThat(send("register", "203.0.113.3").statusCode()).isEqualTo(429);
        assertThat(send("register", "203.0.113.4").statusCode()).isEqualTo(400);
    }
}
