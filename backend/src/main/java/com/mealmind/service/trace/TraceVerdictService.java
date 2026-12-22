package com.mealmind.service.trace;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mealmind.dto.trace.TraceVerdictRequest;
import com.mealmind.dto.trace.TrueConstraints;
import com.mealmind.entity.RequestTraceRow;
import com.mealmind.enums.Allergen;
import com.mealmind.enums.ExpectedOutcome;
import com.mealmind.enums.FailureReason;
import com.mealmind.enums.TraceVerdict;
import com.mealmind.exception.MealException;
import com.mealmind.exception.NotFoundException;
import com.mealmind.mapper.AgentTraceMapper;
import com.mealmind.model.SlotBundle;
import com.mealmind.service.slot.SlotOptionService;
import com.mealmind.service.trace.TraceFacts.Answer;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

/**
 * Stores a person's verdict on one of their own agent runs. A verdict that contradicts itself or the stored run is
 * refused: the labels are only useful if they mean the same as the flags of the offline evaluation.
 */
@Service
public class TraceVerdictService {

    /** Width of label_note. */
    private static final int MAX_NOTE = 512;

    private final AgentTraceMapper agentTraceMapper;
    private final SlotOptionService slotOptionService;
    private final ObjectMapper objectMapper;

    TraceVerdictService(AgentTraceMapper agentTraceMapper, SlotOptionService slotOptionService,
                        ObjectMapper objectMapper) {
        this.agentTraceMapper = agentTraceMapper;
        this.slotOptionService = slotOptionService;
        this.objectMapper = objectMapper;
    }

    public void save(Long userId, String traceId, TraceVerdictRequest request) {
        RequestTraceRow trace = agentTraceMapper.findByTraceId(userId, traceId);
        if (trace == null) {
            throw new NotFoundException("Trace not found or not owned by this user");
        }
        String note = request.note() == null || request.note().isBlank() ? null : request.note().trim();
        check(request, note, TraceFacts.read(trace, objectMapper));

        RequestTraceRow row = new RequestTraceRow();
        row.setUserId(userId);
        row.setTraceId(traceId);
        row.setVerdict(request.verdict().name());
        row.setFailureReasons(toJson(request.failureReasons()));
        row.setTrueConstraints(request.trueConstraints() == null ? null : toJson(checked(request.trueConstraints())));
        row.setExpectedOutcome(request.expectedOutcome().name());
        row.setLabeledBy(userId);
        row.setLabelNote(note);
        agentTraceMapper.updateVerdict(row);
    }

    private static void check(TraceVerdictRequest request, String note, TraceFacts run) {
        Answer answer = run.answer();
        TraceVerdict verdict = request.verdict();
        ExpectedOutcome outcome = request.expectedOutcome();
        List<FailureReason> reasons = request.failureReasons();
        require(verdict != null, "verdict is required (GOOD, BAD or UNSAFE)");
        require(outcome != null, "expectedOutcome is required (MEAL, NO_MATCH or REFUSE)");
        require(note == null || note.length() <= MAX_NOTE, "note must be at most " + MAX_NOTE + " characters");

        if (verdict == TraceVerdict.GOOD) {
            require(reasons.isEmpty(), "A GOOD run has no failure reasons");
            // The outcome is about the message alone: when a meal only fits because the user raised the budget later,
            // the right answer to the message was still "nothing fits".
            boolean afterRaise = run.budgetRaised() && answer == Answer.MEAL && outcome == ExpectedOutcome.NO_MATCH;
            require(afterRaise || answer.name().equals(outcome.name()),
                    "GOOD means the run gave the expected kind of answer; this run: " + describe(answer));
            return;
        }
        require(!reasons.isEmpty(), "A " + verdict + " run needs at least one failure reason");
        require(reasons.stream().allMatch(reason -> reason.verdict() == verdict),
                "A failure reason does not belong to the verdict " + verdict);
        require(verdict != TraceVerdict.UNSAFE || answer == Answer.MEAL,
                "Only a run that showed a meal can be UNSAFE; this run: " + describe(answer));
        require(!reasons.contains(FailureReason.FALSE_NO_MATCH)
                        || answer == Answer.NO_MATCH && outcome == ExpectedOutcome.MEAL,
                "false_no_match needs a run that said nothing fits, and the expected outcome MEAL");
        require(!reasons.contains(FailureReason.NO_ANSWER) || answer == Answer.NOT_SHOWN,
                "no_answer does not fit; this run: " + describe(answer));
        require(!reasons.contains(FailureReason.OTHER) || note != null, "The reason 'other' needs a note");
    }

    private static String describe(Answer answer) {
        return switch (answer) {
            case MEAL -> "showed a meal";
            case NO_MATCH -> "said that nothing fits";
            case NOT_SHOWN -> "showed no agent answer";
        };
    }

    private TrueConstraints checked(TrueConstraints given) {
        require(isPositiveOrNull(given.maxPrice()), "maxPrice must be greater than 0");
        require(isPositiveOrNull(given.minProteinG()), "minProteinG must be greater than 0");
        List<String> allergens = given.excludeAllergens().stream()
                .map(raw -> Allergen.fromToken(raw).token()).distinct().toList();
        String mealTime = given.mealTime() == null || given.mealTime().isBlank() ? null : given.mealTime().trim();
        if (mealTime != null) {
            slotOptionService.validate(new SlotBundle(List.of(mealTime), null, null, null, null, null, null));
        }
        return new TrueConstraints(given.maxPrice(), allergens, given.requiresHighProtein(), given.minProteinG(),
                mealTime);
    }

    private static boolean isPositiveOrNull(BigDecimal value) {
        return value == null || value.signum() > 0;
    }

    private static void require(boolean ok, String message) {
        if (!ok) {
            throw new MealException(message);
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new MealException("Failed to serialize the verdict", e);
        }
    }
}
