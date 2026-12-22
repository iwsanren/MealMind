package com.mealmind.service.trace;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mealmind.dto.trace.TraceExport;
import com.mealmind.dto.trace.TrueConstraints;
import com.mealmind.entity.FeedbackRow;
import com.mealmind.entity.RequestTraceRow;
import com.mealmind.enums.ExpectedOutcome;
import com.mealmind.enums.SourceMode;
import com.mealmind.enums.TraceVerdict;
import com.mealmind.exception.MealException;
import com.mealmind.exception.NotFoundException;
import com.mealmind.mapper.AgentTraceMapper;
import com.mealmind.mapper.FeedbackMapper;
import com.mealmind.mapper.MealMapper;
import com.mealmind.model.MealItem;
import com.mealmind.service.meal.MealService;
import com.mealmind.service.session.SessionStateService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Turns one user's labeled traces into input for evaluation/run_eval.py: the cases, and the menu they need. The menu
 * at the time of a run is not stored anywhere, so the export takes today's and marks the cases it may not fit.
 */
@Service
public class TraceExportService {

    /** Newest first; far more than one person labels by hand. */
    private static final int MAX_TRACES = 1000;
    private static final int MAX_FEEDBACK = 1000;

    private final AgentTraceMapper agentTraceMapper;
    private final FeedbackMapper feedbackMapper;
    private final MealMapper mealMapper;
    private final MealService mealService;
    private final SessionStateService sessionStateService;
    private final ObjectMapper objectMapper;

    TraceExportService(AgentTraceMapper agentTraceMapper, FeedbackMapper feedbackMapper, MealMapper mealMapper,
                       MealService mealService, SessionStateService sessionStateService, ObjectMapper objectMapper) {
        this.agentTraceMapper = agentTraceMapper;
        this.feedbackMapper = feedbackMapper;
        this.mealMapper = mealMapper;
        this.mealService = mealService;
        this.sessionStateService = sessionStateService;
        this.objectMapper = objectMapper;
    }

    /** One transaction, so the cases and the menu describe the same moment. */
    @Transactional(readOnly = true)
    public TraceExport export(Long userId, SourceMode library) {
        List<MealItem> meals = (library == SourceMode.PERSONAL
                ? mealService.findPersonalMeals(userId) : mealService.findPublicMeals())
                .stream().sorted(Comparator.comparing(MealItem::id)).toList();
        Set<Long> mealIds = meals.stream().map(MealItem::id).collect(Collectors.toSet());
        LocalDateTime menuChangedAt = mealMapper.findLastChange(library == SourceMode.PERSONAL, userId);
        List<FeedbackRow> feedback = feedbackMapper.findRecentByUser(userId, MAX_FEEDBACK);

        List<TraceExport.Case> cases = new ArrayList<>();
        int notConfirmed = 0;
        int otherLibrary = 0;
        int unusable = 0;
        for (RequestTraceRow trace : agentTraceMapper.findWithVerdict(userId, MAX_TRACES)) {
            TraceFacts facts = TraceFacts.read(trace, objectMapper);
            SourceMode used = libraryOf(trace);
            if (used == null || facts.userMessage() == null) {
                unusable++;
            } else if (used != library) {
                otherLibrary++;
            } else if (trace.getTrueConstraints() == null) {
                notConfirmed++;
            } else {
                boolean menuChanged = !mealIds.containsAll(facts.seenMealIds())
                        || menuChangedAt != null && menuChangedAt.isAfter(trace.getCreatedAt());
                List<Long> disliked = dislikedBefore(trace.getCreatedAt(), feedback).stream()
                        .filter(mealIds::contains).sorted().toList();
                cases.add(toCase(trace, facts.userMessage(), disliked, menuChanged));
            }
        }
        return new TraceExport(cases, meals.stream().map(TraceExport.Meal::from).toList(),
                new TraceExport.Skipped(notConfirmed, otherLibrary, unusable));
    }

    /** The meal library is a property of the chat; null when the chat is gone or the run came from a script. */
    private SourceMode libraryOf(RequestTraceRow trace) {
        try {
            return sessionStateService.find(trace.getSessionId(), trace.getUserId()).sourceMode();
        } catch (NotFoundException e) {
            return null;
        }
    }

    /** Meals whose latest reaction before the run was a dislike. The rows are sorted newest first. */
    private static List<Long> dislikedBefore(LocalDateTime time, List<FeedbackRow> feedback) {
        Map<Long, String> latest = new HashMap<>();
        for (FeedbackRow row : feedback) {
            if (row.getCreatedAt().isBefore(time)) {
                latest.putIfAbsent(row.getItemId(), row.getAction());
            }
        }
        return latest.entrySet().stream().filter(entry -> "DISLIKE".equals(entry.getValue()))
                .map(Map.Entry::getKey).toList();
    }

    private TraceExport.Case toCase(RequestTraceRow trace, String message, List<Long> disliked, boolean menuChanged) {
        try {
            TrueConstraints limits = objectMapper.readValue(trace.getTrueConstraints(), TrueConstraints.class);
            return new TraceExport.Case("real_" + trace.getId(), "real", message, limits.maxPrice(),
                    limits.excludeAllergens(), limits.requiresHighProtein(), limits.minProteinG(), disliked,
                    limits.mealTime(), ExpectedOutcome.valueOf(trace.getExpectedOutcome()),
                    TraceVerdict.valueOf(trace.getVerdict()), objectMapper.readTree(trace.getFailureReasons()),
                    menuChanged);
        } catch (JsonProcessingException e) {
            throw new MealException("The stored label of a trace cannot be read", e);
        }
    }
}
