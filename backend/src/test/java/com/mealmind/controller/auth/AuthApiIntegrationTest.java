package com.mealmind.controller.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Register, log in and ask "who am I" through the real filter chain and the real database. The log levels are turned
 * up on purpose: secrets must stay out of the log even when somebody debugs. Rolled back after each test.
 */
@SpringBootTest(properties = {
        "logging.level.org.springframework.web=TRACE",
        "logging.level.org.springframework.security=TRACE",
        "logging.level.com.mealmind=DEBUG"
})
@AutoConfigureMockMvc
@Transactional
@ExtendWith(OutputCaptureExtension.class)
class AuthApiIntegrationTest {

    private static final String PASSWORD = "fake-password-for-tests";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbc;

    private final String email = "it-" + UUID.randomUUID() + "@example.com";

    private ResultActions send(String path, String withEmail, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/" + path).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("email", withEmail, "password", password))));
    }

    private String logIn() throws Exception {
        String body = send("login", email, PASSWORD).andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(3600))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("accessToken").asText();
    }

    @Test
    void registerThenLogInThenReadTheOwnAccount() throws Exception {
        send("register", email.toUpperCase(), PASSWORD)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(content().string(not(containsString("assword"))));

        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + logIn()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void theDatabaseHoldsABcryptHashNotThePassword() throws Exception {
        send("register", email, PASSWORD).andExpect(status().isCreated());

        String stored = jdbc.queryForObject("SELECT password_hash FROM app_user WHERE email = ?", String.class, email);
        assertThat(stored).startsWith("$2a$10$").hasSize(60).doesNotContain(PASSWORD);
    }

    @Test
    void aTakenEmailIsA409EvenInAnotherSpelling() throws Exception {
        send("register", email, PASSWORD).andExpect(status().isCreated());

        send("register", " " + email.toUpperCase(), PASSWORD)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("This email is already registered"));
    }

    @Test
    void wrongPasswordUnknownEmailAndLegacyAccountAllGetTheSame401() throws Exception {
        send("register", email, PASSWORD).andExpect(status().isCreated());

        for (String who : new String[]{email, "nobody-" + email, "legacy-user-1@mealmind.invalid"}) {
            send("login", who, "a-wrong-password")
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("Email or password is incorrect"));
        }
    }

    @Test
    void invalidRegistrationsAre400() throws Exception {
        send("register", "not-an-email", PASSWORD).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").isNotEmpty());
        send("register", email, "short").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", not(containsString("short"))));
        for (String broken : new String[]{"", "null", "{\"email\":\"a@example.com\",\"password\":\"" + PASSWORD}) {
            mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(broken))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Request body must be valid JSON"));
        }
    }

    @Test
    void meNeedsAValidToken() throws Exception {
        send("register", email, PASSWORD).andExpect(status().isCreated());
        String token = logIn();
        // flip a character in the middle of the signature (the last one can carry unused bits)
        int i = token.lastIndexOf('.') + 10;
        String tampered = token.substring(0, i) + (token.charAt(i) == 'A' ? 'B' : 'A') + token.substring(i + 1);

        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.message").value("Authentication required"));
        for (String bad : new String[]{tampered, "not-a-token"}) {
            mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + bad))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("Authentication required"));
        }
    }

    @Test
    void aTokenOfADeletedAccountIsA401() throws Exception {
        send("register", email, PASSWORD).andExpect(status().isCreated());
        String token = logIn();
        jdbc.update("DELETE FROM app_user WHERE email = ?", email);

        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    /** B1 only adds the login; the older endpoints must work exactly as before. */
    @Test
    void theOlderEndpointsStillWorkWithoutALogin() throws Exception {
        mockMvc.perform(get("/api/v1/meals/public")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/meals/personal").header("X-User-Id", "987654345"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(post("/api/v1/sessions")).andExpect(status().isOk());
    }

    @Test
    void passwordsHashesAndTokensNeverReachTheLog(CapturedOutput output) throws Exception {
        String wrong = "a-wrong-fake-password";
        send("register", email, PASSWORD).andExpect(status().isCreated());
        send("login", email, wrong).andExpect(status().isUnauthorized());
        send("login", "nobody-" + email, wrong).andExpect(status().isUnauthorized());
        String token = logIn();
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        String forged = token.substring(0, token.lastIndexOf('.')) + ".forged-signature";
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + forged))
                .andExpect(status().isUnauthorized());
        String hash = jdbc.queryForObject("SELECT password_hash FROM app_user WHERE email = ?", String.class, email);

        // first prove that the detailed log really was captured, so the checks below are not empty
        assertThat(output.getAll()).contains("/api/v1/auth/login", "CredentialsRequest[redacted]");
        // plain booleans: a failing doesNotContain would itself print the secret
        assertThat(output.getAll().contains(PASSWORD)).as("password in log").isFalse();
        assertThat(output.getAll().contains(wrong)).as("wrong password in log").isFalse();
        assertThat(output.getAll().contains(hash)).as("hash in log").isFalse();
        assertThat(output.getAll().contains(token)).as("token in log").isFalse();
        assertThat(output.getAll().contains(token.split("\\.")[2])).as("token signature in log").isFalse();
        assertThat(output.getAll().contains("forged-signature")).as("rejected token in log").isFalse();
    }
}
