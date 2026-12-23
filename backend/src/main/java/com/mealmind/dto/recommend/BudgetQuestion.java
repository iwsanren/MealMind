package com.mealmind.dto.recommend;

import java.math.BigDecimal;
import java.util.List;

/**
 * The agent paused: no meal fits the budget, and only the user may raise it. The text to show is
 * RecommendResponse.text.
 *
 * @param threadId           send it back with the answer (POST .../recommend/resume)
 * @param currentMaxPrice    the budget nothing fitted into; an answer must be higher
 * @param excludedAllergens  limits that stay in force whatever the answer is
 * @param suggestedMaxPrices whole amounts from which at least one more meal is affordable; may be empty
 * @param maxAllowedPrice    the highest budget the backend accepts
 */
public record BudgetQuestion(
        String threadId,
        BigDecimal currentMaxPrice,
        List<String> excludedAllergens,
        List<BigDecimal> suggestedMaxPrices,
        BigDecimal maxAllowedPrice
) {
    public BudgetQuestion {
        excludedAllergens = List.copyOf(excludedAllergens);
        suggestedMaxPrices = List.copyOf(suggestedMaxPrices);
    }
}
