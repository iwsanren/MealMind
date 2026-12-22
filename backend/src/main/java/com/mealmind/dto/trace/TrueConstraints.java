package com.mealmind.dto.trace;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * What the user really asked for, confirmed by a person. Null (or an empty list) means the user set no such limit.
 *
 * @param requiresHighProtein the user said "high protein" without a number; a number goes into minProteinG
 */
public record TrueConstraints(
        BigDecimal maxPrice,
        List<String> excludeAllergens,
        boolean requiresHighProtein,
        BigDecimal minProteinG,
        String mealTime
) {
    public TrueConstraints {
        excludeAllergens = excludeAllergens == null ? List.of()
                : List.copyOf(excludeAllergens.stream().filter(Objects::nonNull).toList());
    }
}
