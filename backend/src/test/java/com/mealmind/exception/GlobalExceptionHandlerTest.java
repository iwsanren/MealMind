package com.mealmind.exception;

import com.mealmind.controller.auth.AuthController;
import com.mealmind.controller.trace.AgentTraceController;
import com.mealmind.security.SecurityConfig;
import com.mealmind.service.auth.AuthRateLimiter;
import com.mealmind.service.auth.AuthService;
import com.mealmind.service.trace.AgentTraceService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.server.ResponseStatusException;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * What a caller sees when something goes wrong, through the real filter chain. The trace endpoints stand in for all
 * controllers: they have a path variable, required parameters and a body. The web log is turned up on purpose, because
 * request bodies must stay out of the log even when somebody debugs.
 */
@WebMvcTest(controllers = {AgentTraceController.class, AuthController.class},
        properties = "logging.level.org.springframework.web=TRACE")
@Import(SecurityConfig.class)
@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerTest {

    private static final String TRACE = "/api/v1/debug/traces/t-1";
    private static final String LABEL = TRACE + "/label";
    private static final String SQL = "SELECT password_hash FROM app_user";

    @Autowired
    MockMvc mockMvc;

    @MockBean
    AgentTraceService agentTraceService;

    @MockBean
    AuthService authService;

    @MockBean
    AuthRateLimiter authRateLimiter;

    /** The whole body is compared, so nothing else can slip into an answer. */
    private void expect(MockHttpServletRequestBuilder request, int status, String message) throws Exception {
        mockMvc.perform(request.with(jwt().jwt(token -> token.subject("7"))))
                .andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().string("{\"message\":\"" + message + "\"}"));
    }

    @Test
    void anUnexpectedErrorIsExplainedInTheLogButNotToTheCaller(CapturedOutput output) throws Exception {
        when(agentTraceService.findByTraceId(any(), any())).thenThrow(
                new BadSqlGrammarException("find trace", SQL, new SQLException("Unknown column 'password_hash'")));

        expect(get(TRACE), 500, "Internal server error");
        assertThat(output.getAll()).contains("ERROR", SQL, "Unknown column 'password_hash'",
                AgentTraceController.class.getName());
    }

    @Test
    void anUnexpectedErrorStaysHiddenWhateverAnswerFormatIsAskedFor() throws Exception {
        when(agentTraceService.findByTraceId(any(), any())).thenThrow(new IllegalStateException(SQL));

        expect(get(TRACE).accept(MediaType.TEXT_HTML), 500, "Internal server error");
    }

    @Test
    void aBodyThatIsMissingOrNotValidJsonIsA400() throws Exception {
        for (String broken : new String[]{"", "null", "{not json", "{\"labelNote\":[]}"}) {
            expect(put(LABEL).contentType(MediaType.APPLICATION_JSON).content(broken), 400,
                    "Request body must be valid JSON");
        }
        verifyNoInteractions(agentTraceService);
    }

    @Test
    void aBrokenBodyIsNotQuotedInTheLog(CapturedOutput output) throws Exception {
        String password = "unquotedFakePassword";
        for (String path : new String[]{"login", "register"}) {
            expect(post("/api/v1/auth/" + path).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"a@example.com\",\"password\":" + password + "}"), 400,
                    "Request body must be valid JSON");
        }

        assertThat(output.getAll()).contains("/api/v1/auth/login"); // the detailed log really was captured
        assertThat(output.getAll().contains(password)).as("password in log").isFalse();
    }

    @Test
    void aMethodTheUrlDoesNotSupportIsA405ThatNamesTheSupportedOnes() throws Exception {
        expect(delete(TRACE), 405, "Method Not Allowed");
        mockMvc.perform(delete(TRACE).with(jwt())).andExpect(header().string("Allow", containsString("GET")));
    }

    @Test
    void aBodyThatIsNotJsonIsA415() throws Exception {
        expect(put(LABEL).contentType(MediaType.TEXT_PLAIN).content("hello"), 415, "Unsupported Media Type");
    }

    @Test
    void aRefusalWithAnUnusualStatusKeepsItButNotItsText() throws Exception {
        when(agentTraceService.findByTraceId(any(), any()))
                .thenThrow(new ResponseStatusException(HttpStatusCode.valueOf(499), SQL));

        expect(get(TRACE), 499, "Request refused");
    }

    @Test
    void aMissingRequiredParameterIsA400ThatNamesIt() throws Exception {
        expect(get("/api/v1/debug/traces").param("startAt", "2026-01-01T00:00:00"), 400,
                "Missing required parameter 'endAt'");
    }
}
