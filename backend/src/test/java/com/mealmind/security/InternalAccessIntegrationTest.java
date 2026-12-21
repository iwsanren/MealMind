package com.mealmind.security;

import com.mealmind.support.TestUsers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.ArrayList;
import java.util.List;

import static com.mealmind.support.ServiceCalls.AI_SERVICE_TOKEN;
import static com.mealmind.support.ServiceCalls.INTERNAL_TOKEN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * /internal/** is for ai-service only, through the real filter chains. The log levels are turned up on purpose: tokens
 * must stay out of the log even when somebody debugs.
 */
@SpringBootTest(properties = {
        "logging.level.org.springframework.web=TRACE",
        "logging.level.org.springframework.security=TRACE",
        "logging.level.com.mealmind=DEBUG"
})
@AutoConfigureMockMvc
@Import(TestUsers.class)
@Transactional
@ExtendWith(OutputCaptureExtension.class)
class InternalAccessIntegrationTest {

    private static final String WRONG = "fake-wrong-token-for-tests-0123456789";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private TestUsers users;
    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;
    @Value("${mealmind.auth.jwt-secret}")
    private String jwtSecret;

    private ResultActions riskCheck(String authorization) throws Exception {
        MockHttpServletRequestBuilder request = post("/internal/v1/risk/check")
                .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"soup\"}");
        return mockMvc.perform(authorization == null ? request : request.header("Authorization", authorization));
    }

    /** Walks over every internal endpoint the application really has. */
    @Test
    void everyInternalEndpointNeedsTheServiceToken() throws Exception {
        String user = users.bearer(users.create());
        List<String> checked = new ArrayList<>();
        for (var mapping : mappings.getHandlerMethods().keySet()) {
            for (String path : mapping.getPatternValues()) {
                if (!path.startsWith("/internal")) {
                    continue;
                }
                for (RequestMethod method : mapping.getMethodsCondition().getMethods()) {
                    String url = path.replaceAll("\\{[^}]+}", "1");
                    mockMvc.perform(request(HttpMethod.valueOf(method.name()), url)
                                    .contentType(MediaType.APPLICATION_JSON).content("{}"))
                            .andExpect(status().isUnauthorized());
                    mockMvc.perform(request(HttpMethod.valueOf(method.name()), url).header("Authorization", user)
                                    .contentType(MediaType.APPLICATION_JSON).content("{}"))
                            .andExpect(status().isUnauthorized());
                    checked.add(method + " " + path);
                }
            }
        }
        assertThat(checked).containsExactlyInAnyOrder("POST /internal/v1/meals/search", "POST /internal/v1/risk/check",
                "POST /internal/v1/traces", "GET /internal/v1/users/{userId}/recent-feedback");
    }

    @Test
    void onlyTheInternalTokenOpensTheInternalApi() throws Exception {
        riskCheck("Bearer " + INTERNAL_TOKEN).andExpect(status().isOk());
        riskCheck("bearer " + INTERNAL_TOKEN).andExpect(status().isOk());

        for (String refused : new String[] {null, "", "Bearer", "Bearer ", INTERNAL_TOKEN, "Basic " + INTERNAL_TOKEN,
                "Bearer " + INTERNAL_TOKEN + "x", "Bearer " + WRONG,
                "Bearer " + AI_SERVICE_TOKEN,      // the token for the other direction
                "Bearer " + jwtSecret}) {
            riskCheck(refused).andExpect(status().isUnauthorized())
                    .andExpect(header().string("WWW-Authenticate", "Bearer"))
                    .andExpect(jsonPath("$.message").value("Authentication required"));
        }
    }

    @Test
    void theServiceTokensAreNoLoginTokens() throws Exception {
        for (String token : new String[] {INTERNAL_TOKEN, AI_SERVICE_TOKEN}) {
            mockMvc.perform(get("/api/v1/meals/personal").header("Authorization", "Bearer " + token))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Test
    void anUnknownInternalUrlIsClosedToStrangersAndA404ForAiService() throws Exception {
        mockMvc.perform(get("/internal/v1/nothing")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/internal/v1/nothing").header("Authorization", "Bearer " + INTERNAL_TOKEN))
                .andExpect(status().isNotFound());
    }

    @Test
    void neitherTheRealNorTheRefusedTokenReachesTheLog(CapturedOutput output) throws Exception {
        riskCheck("Bearer " + WRONG).andExpect(status().isUnauthorized());
        riskCheck("Bearer " + INTERNAL_TOKEN).andExpect(status().isOk());

        // first prove that the detailed log really was captured, so the checks below are not empty
        assertThat(output.getAll()).contains("Refused a call to the internal API", "Securing POST /internal/v1/risk/check");
        assertThat(output.getAll().contains(WRONG)).as("refused token in log").isFalse();
        assertThat(output.getAll().contains(INTERNAL_TOKEN)).as("internal token in log").isFalse();
        assertThat(output.getAll().contains(AI_SERVICE_TOKEN)).as("ai-service token in log").isFalse();
    }
}
