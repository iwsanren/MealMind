package com.mealmind.service.recommend;

import com.mealmind.config.AgentProperties;
import com.mealmind.dto.recommend.RecommendResponse;
import com.mealmind.dto.recommend.RecommendResponse.Source;
import com.mealmind.dto.recommend.ResumeRequest;
import com.mealmind.enums.SessionPhase;
import com.mealmind.enums.SourceMode;
import com.mealmind.exception.ConflictException;
import com.mealmind.exception.MealException;
import com.mealmind.exception.NotFoundException;
import com.mealmind.model.MealFacts;
import com.mealmind.model.MealItem;
import com.mealmind.model.MealSearchRequest;
import com.mealmind.model.PendingQuestion;
import com.mealmind.model.SessionState;
import com.mealmind.model.SlotBundle;
import com.mealmind.service.clarify.ClarifyRuleService;
import com.mealmind.service.meal.MealRankService;
import com.mealmind.service.meal.MealSearchService;
import com.mealmind.service.meal.MealService;
import com.mealmind.service.recommend.AgentClient.AgentAnswer;
import com.mealmind.service.recommend.AgentClient.AgentCallException;
import com.mealmind.service.recommend.AgentClient.AgentOutcome;
import com.mealmind.service.recommend.AgentClient.AgentQuestion;
import com.mealmind.service.recommend.AgentClient.AgentRecommendation;
import com.mealmind.service.recommend.AgentClient.AgentRequest;
import com.mealmind.service.risk.RiskGuardService;
import com.mealmind.service.session.SessionStateService;
import com.mealmind.service.slot.SlotMergeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The agent's budget question: how it reaches the user, who may answer it, and what the answer changes. */
class RecommendationQuestionTest {

    private static final String SESSION = "sess_1";
    private static final long USER = 7L;
    private static final String THREAD = "run_1";

    private SessionStateService sessions;
    private MealSearchService search;
    private MealRankService rank;
    private MealService meals;
    private AgentClient agent;

    @BeforeEach
    void setUp() {
        sessions = mock(SessionStateService.class);
        search = mock(MealSearchService.class);
        rank = mock(MealRankService.class);
        meals = mock(MealService.class);
        agent = mock(AgentClient.class);
        sessionHas(null);
    }

    private RecommendationService service(boolean enabled, boolean allowQuestions) {
        RuleSlotExtractor slotExtractor = mock(RuleSlotExtractor.class);
        when(slotExtractor.extract(any())).thenReturn(dinner());
        return new RecommendationService(sessions, new RiskGuardService(), slotExtractor, new SlotMergeService(),
                new HardConstraintExtractor(), new ClarifyRuleService(), search, rank, meals, agent,
                new AgentProperties(enabled, "http://unused", 1000, 1000, allowQuestions));
    }

    private RecommendResponse answer(String decision, String maxPrice, String note) {
        return service(true, true).resume(SESSION, USER, new ResumeRequest(THREAD, decision,
                maxPrice == null ? null : new BigDecimal(maxPrice), note));
    }

    private void sessionHas(PendingQuestion question) {
        when(sessions.find(SESSION, USER)).thenReturn(new SessionState(SESSION, USER, SessionPhase.CLARIFY,
                SourceMode.PUBLIC, dinner(), List.of(3L), question));
    }

    /** "dinner under 3, allergic to shrimp" was asked, and the agent stopped at the budget. */
    private static PendingQuestion open() {
        return new PendingQuestion(THREAD, new BigDecimal("3"), List.of("shellfish"), false, true);
    }

    private static SlotBundle dinner() {
        return new SlotBundle(List.of("Dinner"), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
    }

    private static MealItem meal(String price, String... allergens) {
        return new MealItem(5L, SourceMode.PUBLIC, null, "Meal 5", dinner(),
                new MealFacts(new BigDecimal(price), new BigDecimal("30"), 500, List.of(allergens)), 0.5);
    }

    private static AgentOutcome question(String currentMaxPrice, String... allergens) {
        return new AgentOutcome(THREAD, "NEEDS_INPUT", null, null, THREAD, new AgentQuestion("relax_budget",
                new BigDecimal(currentMaxPrice), List.of(allergens), "Do you want to raise the budget?"));
    }

    private static AgentOutcome picked(Long mealId) {
        return new AgentOutcome(THREAD, "SUCCESS", new AgentRecommendation(mealId, null, "Because.", null), null,
                null, null);
    }

    private void agentPicks(MealItem meal) {
        when(agent.resume(eq(THREAD), any())).thenReturn(picked(5L));
        when(meals.findAccessibleMeals(List.of(5L), USER)).thenReturn(List.of(meal));
    }

    private void rulesFind(MealItem... found) {
        when(search.search(any())).thenReturn(List.of(found));
        when(rank.rank(any())).thenReturn(List.of(found));
    }

    private SessionState saved() {
        ArgumentCaptor<SessionState> captor = ArgumentCaptor.forClass(SessionState.class);
        verify(sessions).save(captor.capture());
        return captor.getValue();
    }

    // ---- the question ----

    @Test
    void theSwitchDecidesWhetherTheAgentMayAsk() {
        when(agent.recommend(any())).thenReturn(picked(null));
        service(true, false).recommend(SESSION, USER, "dinner under 3 euros", false);
        service(true, true).recommend(SESSION, USER, "dinner under 3 euros", false);

        ArgumentCaptor<AgentRequest> sent = ArgumentCaptor.forClass(AgentRequest.class);
        verify(agent, times(2)).recommend(sent.capture());
        assertThat(sent.getAllValues()).extracting(AgentRequest::allowQuestions).containsExactly(null, true);
    }

    @Test
    void aQuestionIsShownWithTheLimitsAndTheAmountsThatWouldHelpAndIsRemembered() {
        when(agent.recommend(any())).thenReturn(question("3", "milk"));
        when(meals.suggestHigherBudgets(SourceMode.PUBLIC, USER, List.of("Dinner"), new BigDecimal("3"),
                new BigDecimal("1000"), List.of("milk", "shellfish"), List.of(3L)))
                .thenReturn(List.of(new BigDecimal("7"), new BigDecimal("9")));

        RecommendResponse response = service(true, true)
                .recommend(SESSION, USER, "dinner under 3 euros, allergic to shrimp", false);

        assertThat(response.source()).isEqualTo(Source.AGENT);
        assertThat(response.text()).isEqualTo("Do you want to raise the budget?");
        assertThat(response.meals()).isEmpty();
        assertThat(response.traceId()).as("no trace is stored before the run ends").isNull();
        assertThat(response.question().threadId()).isEqualTo(THREAD);
        assertThat(response.question().currentMaxPrice()).isEqualByComparingTo("3");
        // the agent searched without milk, our own rules read shellfish: both stay
        assertThat(response.question().excludedAllergens()).containsExactly("milk", "shellfish");
        assertThat(response.question().suggestedMaxPrices()).containsExactly(new BigDecimal("7"), new BigDecimal("9"));
        assertThat(response.question().maxAllowedPrice()).isEqualByComparingTo("1000");

        SessionState saved = saved();
        assertThat(saved.phase()).isEqualTo(SessionPhase.CLARIFY);
        assertThat(saved.lastRecommendations()).containsExactly(3L);
        assertThat(saved.question()).isEqualTo(new PendingQuestion(THREAD, new BigDecimal("3"),
                List.of("milk", "shellfish"), false, true));
    }

    @Test
    void aQuestionWeCannotPutToTheUserFallsBackToTheRules() {
        rulesFind();
        when(agent.recommend(any())).thenReturn(new AgentOutcome(THREAD, "NEEDS_INPUT", null, null, THREAD, null));

        RecommendResponse response = service(true, true).recommend(SESSION, USER, "dinner", false);

        assertThat(response.source()).isEqualTo(Source.RULES);
        assertThat(response.fallbackReason()).isEqualTo("AGENT_NEEDS_INPUT");
        assertThat(response.question()).isNull();
    }

    @Test
    void anEngineThatCannotPauseFallsBackToTheRules() {
        rulesFind();
        doThrow(new AgentCallException("AGENT_QUESTIONS_NOT_SUPPORTED", null)).when(agent).recommend(any());

        RecommendResponse response = service(true, true).recommend(SESSION, USER, "dinner", false);

        assertThat(response.source()).isEqualTo(Source.RULES);
        assertThat(response.fallbackReason()).isEqualTo("AGENT_QUESTIONS_NOT_SUPPORTED");
    }

    @Test
    void aNewMessageClosesTheOldQuestion() {
        sessionHas(open());
        when(agent.recommend(any())).thenReturn(picked(null));

        service(true, true).recommend(SESSION, USER, "breakfast instead", false);

        assertThat(saved().question()).isEqualTo(open().closed());
    }

    // ---- the answer ----

    @Test
    void aHigherBudgetContinuesTheRunAndTheSecondCheckUsesTheNewBudget() {
        sessionHas(open());
        agentPicks(meal("11.50", "milk"));      // far above the 3 euros of the first message

        RecommendResponse response = answer("raise_budget", "12", "  thanks ");

        assertThat(response.source()).isEqualTo(Source.AGENT);
        assertThat(response.meals()).extracting("id").containsExactly(5L);
        assertThat(response.traceId()).isEqualTo(THREAD);
        assertThat(response.question()).isNull();
        verify(agent).resume(THREAD, new AgentAnswer(USER, "raise_budget", new BigDecimal("12"), "thanks"));
        SessionState saved = saved();
        assertThat(saved.phase()).isEqualTo(SessionPhase.RECOMMEND);
        assertThat(saved.lastRecommendations()).containsExactly(5L);
        assertThat(saved.slots().mealTime()).containsExactly("Dinner");
        assertThat(saved.question().open()).isFalse();
    }

    @Test
    void anAnswerOverTheDailySpendingCapIsServedByTheRulesWithTheNewBudget() {
        sessionHas(open());
        rulesFind(meal("11", "milk"));
        when(agent.resume(eq(THREAD), any()))
                .thenReturn(new AgentOutcome(THREAD, "USER_DAILY_LIMIT", null, "cap reached", null, null));

        RecommendResponse response = answer("raise_budget", "12", null);

        assertThat(response.source()).isEqualTo(Source.RULES);
        assertThat(response.fallbackReason()).isEqualTo("AGENT_USER_DAILY_LIMIT");
        assertThat(response.meals()).extracting("id").containsExactly(5L);
        ArgumentCaptor<MealSearchRequest> captor = ArgumentCaptor.forClass(MealSearchRequest.class);
        verify(search).search(captor.capture());
        assertThat(captor.getValue().maxPrice()).isEqualByComparingTo("12");
        assertThat(captor.getValue().excludeAllergens()).containsExactly("shellfish");
        assertThat(saved().question().open()).isFalse();
    }

    @Test
    void aMealAboveTheNewBudgetOrWithTheOldAllergenIsNeverShown() {
        rulesFind();
        for (MealItem bad : List.of(meal("12.50"), meal("10", "shellfish"))) {
            sessionHas(open());
            agentPicks(bad);
            RecommendResponse response = answer("raise_budget", "12", null);
            assertThat(response.source()).isEqualTo(Source.RULES);
            assertThat(response.fallbackReason()).isEqualTo("AGENT_FAILED_BACKEND_CHECK");
            assertThat(response.meals()).isEmpty();
        }
    }

    @Test
    void anAllergyInTheNoteIsAddedToTheLimits() {
        rulesFind();
        sessionHas(open());
        agentPicks(meal("10", "milk"));

        RecommendResponse response = answer("raise_budget", "12", "but I can't have milk either, max 5 euros");

        assertThat(response.fallbackReason()).isEqualTo("AGENT_FAILED_BACKEND_CHECK");
        ArgumentCaptor<MealSearchRequest> captor = ArgumentCaptor.forClass(MealSearchRequest.class);
        verify(search).search(captor.capture());
        assertThat(captor.getValue().excludeAllergens()).containsExactlyInAnyOrder("milk", "shellfish");
        assertThat(captor.getValue().maxPrice()).as("the amount field decides, not the note").isEqualByComparingTo("12");
    }

    @Test
    void aDeclineSendsNoAmountAndEndsWithTheAgentsNoMatch() {
        sessionHas(open());
        when(agent.resume(eq(THREAD), any())).thenReturn(picked(null));

        RecommendResponse response = answer("decline", "50", " ");

        verify(agent).resume(THREAD, new AgentAnswer(USER, "decline", null, null));
        assertThat(response.source()).isEqualTo(Source.AGENT);
        assertThat(response.meals()).isEmpty();
        assertThat(saved().question().open()).isFalse();
    }

    @Test
    void aSecondQuestionReplacesTheFirstAndKeepsEveryLimit() {
        sessionHas(open());
        when(agent.resume(eq(THREAD), any())).thenReturn(question("4", "shellfish"));

        RecommendResponse response = answer("raise_budget", "4", "no eggs please");

        assertThat(response.question().currentMaxPrice()).isEqualByComparingTo("4");
        assertThat(response.question().excludedAllergens()).containsExactly("egg", "shellfish");
        assertThat(saved().question()).isEqualTo(new PendingQuestion(THREAD, new BigDecimal("4"),
                List.of("egg", "shellfish"), false, true));
    }

    @Test
    void ifTheAgentFailsNowTheRulesAnswerWithTheNewBudgetAndTheQuestionIsClosed() {
        for (String reason : List.of("AGENT_TIMEOUT", "AGENT_UNREACHABLE", "AGENT_RATE_LIMITED")) {
            setUp();
            sessionHas(open());
            rulesFind(meal("11"));
            doThrow(new AgentCallException(reason, null)).when(agent).resume(any(), any());

            RecommendResponse response = answer("raise_budget", "12", null);

            assertThat(response.source()).isEqualTo(Source.RULES);
            assertThat(response.fallbackReason()).isEqualTo(reason);
            assertThat(response.meals()).extracting("id").containsExactly(5L);
            ArgumentCaptor<MealSearchRequest> captor = ArgumentCaptor.forClass(MealSearchRequest.class);
            verify(search).search(captor.capture());
            assertThat(captor.getValue().maxPrice()).isEqualByComparingTo("12");
            assertThat(captor.getValue().excludeAllergens()).containsExactly("shellfish");
            assertThat(saved().question().open()).isFalse();
        }
    }

    @Test
    void anAllergyThatCannotBeFilteredStillStopsTheRules() {
        sessionHas(new PendingQuestion(THREAD, new BigDecimal("3"), List.of(), true, true));
        doThrow(new AgentCallException("AGENT_TIMEOUT", null)).when(agent).resume(any(), any());

        assertThat(answer("raise_budget", "12", null).text()).contains("allergy I can't filter");
        verify(search, never()).search(any());

        sessionHas(open());
        assertThat(answer("raise_budget", "12", "I am allergic to kiwi").text()).contains("allergy I can't filter");
    }

    @Test
    void withTheAgentSwitchedOffInTheMeantimeTheRulesAnswer() {
        sessionHas(open());
        rulesFind(meal("11"));

        RecommendResponse response = service(false, true).resume(SESSION, USER,
                new ResumeRequest(THREAD, "raise_budget", new BigDecimal("12"), null));

        assertThat(response.fallbackReason()).isEqualTo("AGENT_DISABLED");
        verify(agent, never()).resume(any(), any());
    }

    @Test
    void aMedicalNoteGetsTheFixedReplyAndTheQuestionStaysOpen() {
        sessionHas(open());

        RecommendResponse response = answer("raise_budget", "12", "it should cure my diabetes");

        assertThat(response.source()).isEqualTo(Source.RISK_GUARD);
        verify(agent, never()).resume(any(), any());
        verify(sessions, never()).save(any());
    }

    // ---- who may answer, and when ----

    @Test
    void anUnknownOrForeignQuestionIsNotFound() {
        assertThatThrownBy(() -> answer("decline", null, null)).isInstanceOf(NotFoundException.class);
        sessionHas(new PendingQuestion("run_other", new BigDecimal("3"), List.of(), false, true));
        assertThatThrownBy(() -> answer("decline", null, null)).isInstanceOf(NotFoundException.class);
        when(sessions.find(SESSION, USER)).thenThrow(new NotFoundException("Session not found for this user"));
        assertThatThrownBy(() -> answer("decline", null, null)).isInstanceOf(NotFoundException.class);
        verify(agent, never()).resume(any(), any());
    }

    @Test
    void aClosedQuestionIsAConflict() {
        sessionHas(open().closed());
        assertThatThrownBy(() -> answer("decline", null, null)).isInstanceOf(ConflictException.class)
                .hasMessageContaining("already been answered or replaced");
        verify(agent, never()).resume(any(), any());
    }

    @Test
    void aRunThatIsGoneOrBusyIsAConflictAndNothingIsMadeUp() {
        sessionHas(open());
        doThrow(new AgentCallException(AgentClient.RUN_NOT_FOUND, null)).when(agent).resume(any(), any());
        assertThatThrownBy(() -> answer("decline", null, null)).isInstanceOf(ConflictException.class)
                .hasMessageContaining("expired");
        doThrow(new AgentCallException(AgentClient.RUN_NOT_WAITING, null)).when(agent).resume(any(), any());
        assertThatThrownBy(() -> answer("decline", null, null)).isInstanceOf(ConflictException.class)
                .hasMessageContaining("already been answered");
        verify(search, never()).search(any());
        verify(sessions, never()).save(any());
    }

    @Test
    void anAnswerThatMakesNoSenseIsRejectedBeforeTheAgentIsCalled() {
        sessionHas(open());
        for (String amount : new String[]{null, "3", "2.99", "-1", "1000.01"}) {
            assertThatThrownBy(() -> answer("raise_budget", amount, null)).as("amount " + amount)
                    .isInstanceOf(MealException.class).hasMessageContaining("maxPrice");
        }
        assertThatThrownBy(() -> answer("allergens_off", "12", null)).isInstanceOf(MealException.class);
        assertThatThrownBy(() -> answer(null, "12", null)).isInstanceOf(MealException.class);
        assertThatThrownBy(() -> answer("decline", null, "x".repeat(301))).isInstanceOf(MealException.class);
        RecommendationService service = service(true, true);
        for (String thread : new String[]{null, " "}) {
            assertThatThrownBy(() -> service.resume(SESSION, USER, new ResumeRequest(thread, "decline", null, null)))
                    .isInstanceOf(MealException.class).hasMessageContaining("threadId");
        }
        verify(agent, never()).resume(any(), any());
    }

    @Test
    void theHighestAllowedAmountIsAccepted() {
        sessionHas(open());
        agentPicks(meal("999"));
        assertThat(answer("raise_budget", "1000", null).source()).isEqualTo(Source.AGENT);
    }
}
