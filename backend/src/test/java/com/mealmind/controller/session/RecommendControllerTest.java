package com.mealmind.controller.session;

import com.mealmind.dto.recommend.BudgetQuestion;
import com.mealmind.dto.recommend.RecommendResponse;
import com.mealmind.dto.recommend.RecommendResponse.Source;
import com.mealmind.dto.recommend.ResumeRequest;
import com.mealmind.exception.ConflictException;
import com.mealmind.exception.MealException;
import com.mealmind.exception.NotFoundException;
import com.mealmind.exception.RateLimitedException;
import com.mealmind.security.SecurityConfig;
import com.mealmind.service.recommend.RecommendRateLimiter;
import com.mealmind.service.recommend.RecommendationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP contract of POST /api/v1/sessions/{id}/recommend. The service is mocked. */
@WebMvcTest(RecommendController.class)
@Import(SecurityConfig.class)
class RecommendControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockBean
    RecommendationService recommendationService;

    /** Allows everything unless a test says otherwise. */
    @MockBean
    RecommendRateLimiter rateLimiter;

    /** A request that carries a verified token of this user. */
    private static RequestPostProcessor user(String id) {
        return jwt().jwt(token -> token.subject(id));
    }

    @Test
    void returnsTheResponseAndPassesUserSessionAndMessage() throws Exception {
        when(recommendationService.recommend("sess_1", 7L, "dinner", false)).thenReturn(
                new RecommendResponse("sess_1", Source.AGENT, null, "Good fit.", List.of(), "run_1", null));

        mockMvc.perform(post("/api/v1/sessions/sess_1/recommend").with(user("7"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"dinner\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("AGENT"))
                .andExpect(jsonPath("$.text").value("Good fit."))
                .andExpect(jsonPath("$.traceId").value("run_1"))
                .andExpect(jsonPath("$.meals").isEmpty());
    }

    @Test
    void modeRulesSwitchesTheAgentOffForThisRequestOnly() throws Exception {
        when(recommendationService.recommend(any(), any(), any(), eq(true))).thenReturn(
                new RecommendResponse("sess_1", Source.RULES, "DISABLED_BY_REQUEST", "ok", List.of(), null, null));

        mockMvc.perform(post("/api/v1/sessions/sess_1/recommend?mode=rules").with(user("1"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"dinner\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fallbackReason").value("DISABLED_BY_REQUEST"));
        verify(recommendationService).recommend("sess_1", 1L, "dinner", true);
    }

    private static final String ANSWER =
            "{\"threadId\":\"run_1\",\"decision\":\"raise_budget\",\"maxPrice\":12.5,\"note\":\"ok\"}";

    @Test
    void aQuestionIsPartOfTheResponse() throws Exception {
        when(recommendationService.recommend("sess_1", 7L, "dinner", false)).thenReturn(
                new RecommendResponse("sess_1", Source.AGENT, null, "Raise it?", List.of(), null,
                        new BudgetQuestion("run_1", new BigDecimal("3"), List.of("milk"),
                                List.of(new BigDecimal("7")), new BigDecimal("1000"))));

        mockMvc.perform(post("/api/v1/sessions/sess_1/recommend").with(user("7"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"dinner\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.question.threadId").value("run_1"))
                .andExpect(jsonPath("$.question.currentMaxPrice").value(3))
                .andExpect(jsonPath("$.question.excludedAllergens[0]").value("milk"))
                .andExpect(jsonPath("$.question.suggestedMaxPrices[0]").value(7))
                .andExpect(jsonPath("$.question.maxAllowedPrice").value(1000));
    }

    @Test
    void anAnswerIsPassedOnWithTheUserOfTheTokenNotOneFromTheBody() throws Exception {
        when(recommendationService.resume(any(), any(), any())).thenReturn(
                new RecommendResponse("sess_1", Source.AGENT, null, "Good fit.", List.of(), "run_1", null));

        mockMvc.perform(post("/api/v1/sessions/sess_1/recommend/resume").with(user("7"))
                        .contentType(MediaType.APPLICATION_JSON).content(ANSWER.replace("}", ",\"userId\":8}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.traceId").value("run_1"));
        verify(recommendationService).resume("sess_1", 7L,
                new ResumeRequest("run_1", "raise_budget", new BigDecimal("12.5"), "ok"));
        verify(rateLimiter).check(7L);
    }

    @Test
    void anAnswerWithoutALoginIsA401() throws Exception {
        mockMvc.perform(post("/api/v1/sessions/sess_1/recommend/resume")
                        .contentType(MediaType.APPLICATION_JSON).content(ANSWER))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(recommendationService);
    }

    @Test
    void answersCountForTheLimitOfTheUser() throws Exception {
        doThrow(new RateLimitedException(6)).when(rateLimiter).check(7L);

        mockMvc.perform(post("/api/v1/sessions/sess_1/recommend/resume").with(user("7"))
                        .contentType(MediaType.APPLICATION_JSON).content(ANSWER))
                .andExpect(status().isTooManyRequests());
        verifyNoInteractions(recommendationService);
    }

    @Test
    void anUnknownQuestionIsA404AndAnAnsweredOneA409() throws Exception {
        when(recommendationService.resume(any(), any(), any()))
                .thenThrow(new NotFoundException("This chat has no such question"))
                .thenThrow(new ConflictException("This question has expired. Please send your request again"));

        mockMvc.perform(post("/api/v1/sessions/sess_1/recommend/resume").with(user("7"))
                        .contentType(MediaType.APPLICATION_JSON).content(ANSWER))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/sessions/sess_1/recommend/resume").with(user("7"))
                        .contentType(MediaType.APPLICATION_JSON).content(ANSWER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("This question has expired. Please send your request again"));
    }

    @Test
    void anUnknownModeIsABadRequest() throws Exception {
        mockMvc.perform(post("/api/v1/sessions/sess_1/recommend?mode=agent").with(user("7"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"dinner\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("mode must be auto or rules"));
    }

    @Test
    void tooManyRequestsOfOneUserAreA429ThatSaysHowLongToWait() throws Exception {
        doThrow(new RateLimitedException(6)).when(rateLimiter).check(7L);

        mockMvc.perform(post("/api/v1/sessions/sess_1/recommend").with(user("7"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"dinner\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "6"))
                .andExpect(jsonPath("$.message").value("Too many requests. Please try again in 6 seconds."));
        verifyNoInteractions(recommendationService);
    }

    @Test
    void businessErrorsBecomeBadRequestsWithAMessage() throws Exception {
        when(recommendationService.recommend(any(), any(), any(), eq(false)))
                .thenThrow(new MealException("Session not found for this user"));

        mockMvc.perform(post("/api/v1/sessions/nope/recommend").with(user("7"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"dinner\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Session not found for this user"));
    }
}
