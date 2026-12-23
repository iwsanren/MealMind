package com.mealmind.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * The budget question a paused agent run put to the user, as the session remembers it. It ties the run to the session
 * (an answer must name this threadId) and keeps the limits that were in force, because the answer itself ("raise it to
 * 12") does not repeat the allergy the user wrote one message earlier.
 *
 * @param threadId          id of the paused run in ai-service
 * @param maxPrice          the budget nothing fitted into
 * @param excludeAllergens  allergens that stay excluded, whatever the user answers
 * @param unresolvedAllergy the user named an allergy that cannot be filtered (see HardConstraintExtractor)
 * @param open              false once the question was answered or a new message replaced it; it is kept (closed) so
 *                          that a late answer can be told apart from an unknown one
 */
public record PendingQuestion(
        String threadId,
        BigDecimal maxPrice,
        List<String> excludeAllergens,
        boolean unresolvedAllergy,
        boolean open
) {
    public PendingQuestion {
        excludeAllergens = excludeAllergens == null ? List.of() : List.copyOf(excludeAllergens);
    }

    public PendingQuestion closed() {
        return new PendingQuestion(threadId, maxPrice, excludeAllergens, unresolvedAllergy, false);
    }
}
