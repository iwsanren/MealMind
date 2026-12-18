package com.mealmind.model;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MealFactsTest {

    @Test
    void unknownAllergensStayNullAndAreNotTurnedIntoNone() {
        assertThat(new MealFacts(null, null, null, null).allergens()).isNull();
    }

    @Test
    void knownEmptyAllergensStayEmpty() {
        assertThat(new MealFacts(null, null, null, List.of()).allergens()).isNotNull().isEmpty();
    }

    @Test
    void allergenTokensAreTrimmedLowerCasedDeduplicatedAndBlankOnesDropped() {
        MealFacts facts = new MealFacts(null, null, null, Arrays.asList(" Milk ", null, "", "  ", "MILK", "Wheat"));

        assertThat(facts.allergens()).containsExactly("milk", "wheat");
    }
}
