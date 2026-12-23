package com.mealmind.dto.recommend;

import java.math.BigDecimal;

/**
 * Body of POST /api/v1/sessions/{sessionId}/recommend/resume: the user's answer to a budget question. There is no user
 * id here on purpose: it comes from the login token.
 *
 * @param threadId from the question
 * @param decision raise_budget or decline
 * @param maxPrice the new budget; required for raise_budget, ignored for decline
 * @param note     optional comment, passed on to the agent
 */
public record ResumeRequest(String threadId, String decision, BigDecimal maxPrice, String note) {
}
