package com.mealmind.service.trace;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.mealmind.entity.RequestTraceRow;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The few things labeling and export need from the events ai-service stored (run_start ... final).
 *
 * @param userMessage  the user's own words, or null when the trace has none
 * @param budgetRaised the agent asked, and the user allowed more than the message says
 * @param seenMealIds  the meals the agent had in front of it
 */
record TraceFacts(Answer answer, String userMessage, boolean budgetRaised, Set<Long> seenMealIds) {

    enum Answer { MEAL, NO_MATCH, NOT_SHOWN }

    /**
     * ai-service (compose_user_message) appends what earlier turns said under this heading. It is context, not the
     * user's request. tests/test_recommend_api.py checks that the text is still the same on that side.
     */
    static final String ADDED_CONTEXT = "\n\n(Soft preferences already known from earlier in this chat;";

    TraceFacts {
        seenMealIds = Set.copyOf(seenMealIds);
    }

    static TraceFacts read(RequestTraceRow row, ObjectMapper objectMapper) {
        JsonNode start = MissingNode.getInstance();
        JsonNode end = MissingNode.getInstance();
        boolean budgetRaised = false;
        for (JsonNode event : events(row.getTraceJson(), objectMapper)) {
            switch (event.path("type").asText()) {
                case "run_start" -> start = event;
                case "resume" -> budgetRaised |= "raise_budget".equals(event.path("decision").asText());
                case "final" -> end = event;
                default -> { }
            }
        }
        Set<Long> seen = new LinkedHashSet<>();
        end.path("candidates_seen").forEach(meal -> seen.add(meal.path("id").asLong()));
        return new TraceFacts(answer(row.getStatus(), end.path("recommendation")),
                ownWords(start.path("user_message").asText("")), budgetRaised, seen);
    }

    private static JsonNode events(String traceJson, ObjectMapper objectMapper) {
        try {
            return objectMapper.readTree(traceJson == null ? "" : traceJson);
        } catch (JsonProcessingException e) {
            return MissingNode.getInstance();
        }
    }

    /** "Shown" as in the evaluation: only a verified answer counts, whatever the backend showed instead of it. */
    private static Answer answer(String status, JsonNode recommendation) {
        if (!"SUCCESS".equals(status) || !recommendation.isObject()) {
            return Answer.NOT_SHOWN;
        }
        return recommendation.path("meal_id").isNumber() ? Answer.MEAL : Answer.NO_MATCH;
    }

    private static String ownWords(String message) {
        int added = message.lastIndexOf(ADDED_CONTEXT);
        String own = (added < 0 ? message : message.substring(0, added)).trim();
        return own.isEmpty() ? null : own;
    }
}
