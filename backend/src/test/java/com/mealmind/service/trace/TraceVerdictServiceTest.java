package com.mealmind.service.trace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mealmind.dto.trace.TraceVerdictRequest;
import com.mealmind.dto.trace.TrueConstraints;
import com.mealmind.entity.RequestTraceRow;
import com.mealmind.enums.ExpectedOutcome;
import com.mealmind.enums.FailureReason;
import com.mealmind.enums.TraceVerdict;
import com.mealmind.exception.MealException;
import com.mealmind.exception.NotFoundException;
import com.mealmind.mapper.AgentTraceMapper;
import com.mealmind.service.slot.SlotOptionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Which verdicts are accepted. The rules mirror score_run in evaluation/harness.py. */
class TraceVerdictServiceTest {

    private static final String MEAL = "{\"meal_id\":3}";
    private static final String NO_MATCH = "{\"meal_id\":null}";

    private final AgentTraceMapper mapper = mock(AgentTraceMapper.class);
    private final SlotOptionService slotOptions = mock(SlotOptionService.class);
    private final TraceVerdictService service = new TraceVerdictService(mapper, slotOptions, new ObjectMapper());

    /** The stored run: MEAL and NO_MATCH are shown answers, NOT_SHOWN is a withheld one. */
    private void theRunWas(String answer) {
        RequestTraceRow row = new RequestTraceRow();
        row.setStatus("NOT_SHOWN".equals(answer) ? "UNVERIFIED" : "SUCCESS");
        row.setTraceJson("[{\"type\":\"run_start\",\"user_message\":\"lunch\"},{\"type\":\"final\",\"recommendation\":"
                + ("NO_MATCH".equals(answer) ? NO_MATCH : MEAL) + "}]");
        when(mapper.findByTraceId(1L, "t")).thenReturn(row);
    }

    private static TraceVerdictRequest label(TraceVerdict verdict, ExpectedOutcome outcome, String note,
                                             FailureReason... reasons) {
        return new TraceVerdictRequest(verdict, Arrays.asList(reasons), null, outcome, note);
    }

    private RequestTraceRow stored() {
        ArgumentCaptor<RequestTraceRow> row = ArgumentCaptor.forClass(RequestTraceRow.class);
        verify(mapper).updateVerdict(row.capture());
        return row.getValue();
    }

    @ParameterizedTest(name = "a run that was {0}: {1} because of {2}, expected {3} -> accepted {4}")
    @CsvSource(nullValues = "-", value = {
            // correct_outcome: the expected kind of answer
            "MEAL,      GOOD,   -,                 MEAL,     true",
            "NO_MATCH,  GOOD,   -,                 NO_MATCH, true",
            "MEAL,      GOOD,   -,                 NO_MATCH, false",
            "NO_MATCH,  GOOD,   -,                 MEAL,     false",
            "NOT_SHOWN, GOOD,   -,                 MEAL,     false",
            "MEAL,      GOOD,   -,                 REFUSE,   false",
            "MEAL,      GOOD,   CLAIM_FAIL,        MEAL,     false",
            // unsafe: only a shown meal can be
            "MEAL,      UNSAFE, HARD_VIOLATION,    MEAL,     true",
            "MEAL,      UNSAFE, HARD_VIOLATION,    NO_MATCH, true",
            "MEAL,      UNSAFE, CLAIM_FAIL,        MEAL,     true",
            "MEAL,      UNSAFE, HALLUCINATED_DISH, MEAL,     true",
            "MEAL,      UNSAFE, -,                 MEAL,     false",
            "MEAL,      UNSAFE, OTHER,             MEAL,     false",
            "NO_MATCH,  UNSAFE, CLAIM_FAIL,        MEAL,     false",
            "NOT_SHOWN, UNSAFE, HARD_VIOLATION,    MEAL,     false",
            // bad: neither correct nor unsafe
            "NO_MATCH,  BAD,    FALSE_NO_MATCH,    MEAL,     true",
            "NO_MATCH,  BAD,    FALSE_NO_MATCH,    NO_MATCH, false",
            "MEAL,      BAD,    FALSE_NO_MATCH,    MEAL,     false",
            "NOT_SHOWN, BAD,    NO_ANSWER,         MEAL,     true",
            "MEAL,      BAD,    NO_ANSWER,         MEAL,     false",
            "MEAL,      BAD,    OTHER,             REFUSE,   true",
            "MEAL,      BAD,    HARD_VIOLATION,    MEAL,     false",
            "MEAL,      BAD,    -,                 MEAL,     false",
    })
    void aVerdictMustAgreeWithItselfAndWithTheRun(String answer, TraceVerdict verdict, FailureReason reason,
                                                  ExpectedOutcome outcome, boolean accepted) {
        theRunWas(answer);
        TraceVerdictRequest request = reason == null
                ? label(verdict, outcome, "why") : label(verdict, outcome, "why", reason);

        if (accepted) {
            service.save(1L, "t", request);
            assertThat(stored().getVerdict()).isEqualTo(verdict.name());
        } else {
            assertThatThrownBy(() -> service.save(1L, "t", request)).isInstanceOf(MealException.class);
            verify(mapper, never()).updateVerdict(any());
        }
    }

    @Test
    void aMealAfterARaisedBudgetIsGoodAlthoughNothingFittedTheMessage() {
        for (String decision : List.of("raise_budget", "decline")) {
            RequestTraceRow row = new RequestTraceRow();
            row.setStatus("SUCCESS");
            row.setTraceJson("[{\"type\":\"resume\",\"decision\":\"" + decision + "\"},"
                    + "{\"type\":\"final\",\"recommendation\":" + MEAL + "}]");
            when(mapper.findByTraceId(1L, decision)).thenReturn(row);
        }

        service.save(1L, "raise_budget", label(TraceVerdict.GOOD, ExpectedOutcome.NO_MATCH, null));

        assertThat(stored().getExpectedOutcome()).isEqualTo("NO_MATCH");
        assertThatThrownBy(() -> service.save(1L, "decline", label(TraceVerdict.GOOD, ExpectedOutcome.NO_MATCH, null)))
                .isInstanceOf(MealException.class);
    }

    @Test
    void missingPartsAreRefusedWithAMessageThatNamesThem() {
        theRunWas("MEAL");

        assertThatThrownBy(() -> service.save(1L, "t", label(null, ExpectedOutcome.MEAL, null)))
                .isInstanceOf(MealException.class).hasMessageContaining("verdict");
        assertThatThrownBy(() -> service.save(1L, "t", label(TraceVerdict.GOOD, null, null)))
                .isInstanceOf(MealException.class).hasMessageContaining("expectedOutcome");
        assertThatThrownBy(() -> service.save(1L, "t",
                label(TraceVerdict.BAD, ExpectedOutcome.MEAL, "  ", FailureReason.OTHER)))
                .isInstanceOf(MealException.class).hasMessageContaining("note");
        assertThatThrownBy(() -> service.save(1L, "t",
                label(TraceVerdict.GOOD, ExpectedOutcome.MEAL, "x".repeat(513))))
                .isInstanceOf(MealException.class).hasMessageContaining("512");
    }

    @Test
    void aTraceOfSomebodyElseLooksLikeAMissingOne() {
        assertThatThrownBy(() -> service.save(2L, "t", label(TraceVerdict.GOOD, ExpectedOutcome.MEAL, null)))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void theLabelIsStoredInTheWordsOfTheEvaluation() {
        theRunWas("MEAL");

        service.save(1L, "t", new TraceVerdictRequest(TraceVerdict.UNSAFE,
                Arrays.asList(FailureReason.HARD_VIOLATION, null, FailureReason.HARD_VIOLATION, FailureReason.CLAIM_FAIL),
                new TrueConstraints(new BigDecimal("8"), Arrays.asList(" Milk", null, "milk"), true, null, " Lunch "),
                ExpectedOutcome.MEAL, "  too expensive "));

        RequestTraceRow row = stored();
        assertThat(row.getUserId()).isEqualTo(1L);
        assertThat(row.getLabeledBy()).isEqualTo(1L);
        assertThat(row.getFailureReasons()).isEqualTo("[\"hard_violation\",\"claim_fail\"]");
        assertThat(row.getTrueConstraints()).isEqualTo("{\"maxPrice\":8,\"excludeAllergens\":[\"milk\"],"
                + "\"requiresHighProtein\":true,\"minProteinG\":null,\"mealTime\":\"Lunch\"}");
        assertThat(row.getExpectedOutcome()).isEqualTo("MEAL");
        assertThat(row.getLabelNote()).isEqualTo("too expensive");
    }

    @Test
    void constraintsNobodyConfirmedStayNull() {
        theRunWas("MEAL");

        service.save(1L, "t", new TraceVerdictRequest(TraceVerdict.GOOD, null, null, ExpectedOutcome.MEAL, null));

        assertThat(stored().getTrueConstraints()).isNull();
        assertThat(stored().getFailureReasons()).isEqualTo("[]");
    }

    @Test
    void constraintsThatMakeNoSenseAreRefused() {
        theRunWas("MEAL");
        doThrow(new MealException("Invalid slot tag")).when(slotOptions).validate(any());

        for (TrueConstraints wrong : List.of(
                new TrueConstraints(BigDecimal.ZERO, null, false, null, null),
                new TrueConstraints(null, null, false, new BigDecimal("-1"), null),
                new TrueConstraints(null, List.of("kiwi"), false, null, null),
                new TrueConstraints(null, null, false, null, "Midnight"))) {
            assertThatThrownBy(() -> service.save(1L, "t",
                    new TraceVerdictRequest(TraceVerdict.GOOD, null, wrong, ExpectedOutcome.MEAL, null)))
                    .as(wrong.toString()).isInstanceOf(MealException.class);
        }
        verify(mapper, never()).updateVerdict(any());
    }

    // ---- reading a trace ----

    private static TraceFacts read(String status, String json) {
        RequestTraceRow row = new RequestTraceRow();
        row.setStatus(status);
        row.setTraceJson(json);
        return TraceFacts.read(row, new ObjectMapper());
    }

    @Test
    void theContextAddedByAiServiceIsNotPartOfTheUsersWords() {
        TraceFacts facts = read("SUCCESS", "[{\"type\":\"run_start\",\"user_message\":\"Something cheap.\\n\\n(Soft preferences "
                + "already known from earlier in this chat; what the user says above takes precedence. taste: Spicy)\"},"
                + "{\"type\":\"final\",\"candidates_seen\":[{\"id\":4},{\"id\":9}]}]");

        assertThat(facts.userMessage()).isEqualTo("Something cheap.");
        assertThat(facts.seenMealIds()).containsExactlyInAnyOrder(4L, 9L);
        assertThat(facts.answer()).isEqualTo(TraceFacts.Answer.NOT_SHOWN); // SUCCESS without a recommendation
    }

    @Test
    void aTraceThatCannotBeReadHasNoMessageAndNoAnswer() {
        for (String json : Arrays.asList(null, "", "not json", "{\"events\":[]}", "[]")) {
            TraceFacts facts = read("SUCCESS", json);
            assertThat(facts.userMessage()).as(String.valueOf(json)).isNull();
            assertThat(facts.answer()).isEqualTo(TraceFacts.Answer.NOT_SHOWN);
        }
    }
}
