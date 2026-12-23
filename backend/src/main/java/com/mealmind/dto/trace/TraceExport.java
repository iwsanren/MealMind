package com.mealmind.dto.trace;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.JsonNode;
import com.mealmind.enums.ExpectedOutcome;
import com.mealmind.enums.TraceVerdict;
import com.mealmind.model.MealItem;

import java.math.BigDecimal;
import java.util.List;

/**
 * Labeled traces of one user as evaluation input. "cases" has the format of evaluation/cases.json and "catalog" that
 * of evaluation/catalog.json. Both come from the same moment, because a case is only meaningful with its menu.
 */
public record TraceExport(List<Case> cases, List<Meal> catalog, Skipped skipped) {

    public TraceExport {
        cases = List.copyOf(cases);
        catalog = List.copyOf(catalog);
    }

    /**
     * Carries no user, session or trace id and no label note. The message is the user's own text, so the file still is
     * private data. The three label fields and menu_changed_since_run are not in cases.json.
     */
    public record Case(
            String id,
            String category,
            @JsonProperty("user_message") String userMessage,
            @JsonProperty("max_price") BigDecimal maxPrice,
            @JsonProperty("exclude_allergens") List<String> excludeAllergens,
            @JsonProperty("requires_high_protein") boolean requiresHighProtein,
            @JsonProperty("min_protein_g") BigDecimal minProteinG,
            @JsonProperty("disliked_meal_ids") List<Long> dislikedMealIds,
            @JsonProperty("meal_time") String mealTime,
            @JsonProperty("expected_outcome") ExpectedOutcome expectedOutcome,
            TraceVerdict verdict,
            @JsonProperty("failure_reasons") JsonNode failureReasons,
            @JsonProperty("menu_changed_since_run") boolean menuChangedSinceRun
    ) {
        public Case {
            excludeAllergens = List.copyOf(excludeAllergens);
            dislikedMealIds = List.copyOf(dislikedMealIds);
        }
    }

    /** A meal without its owner: personal meals are exported as PUBLIC, the only library the evaluation knows. */
    @JsonPropertyOrder({"id", "sourceType", "ownerUserId", "name", "mealTime", "mood", "scene", "healthGoal", "cuisine",
            "taste", "convenience", "price", "proteinG", "calories", "allergens"})
    public record Meal(
            Long id, String sourceType, Long ownerUserId, String name,
            List<String> mealTime, List<String> mood, List<String> scene, List<String> healthGoal,
            List<String> cuisine, List<String> taste, List<String> convenience,
            BigDecimal price, BigDecimal proteinG, Integer calories, List<String> allergens
    ) {
        public Meal {
            mealTime = List.copyOf(mealTime);
            mood = List.copyOf(mood);
            scene = List.copyOf(scene);
            healthGoal = List.copyOf(healthGoal);
            cuisine = List.copyOf(cuisine);
            taste = List.copyOf(taste);
            convenience = List.copyOf(convenience);
            allergens = allergens == null ? null : List.copyOf(allergens); // null = unknown, [] = none
        }

        public static Meal from(MealItem meal) {
            return new Meal(meal.id(), "PUBLIC", null, meal.name(),
                    meal.slots().mealTime(), meal.slots().mood(), meal.slots().scene(), meal.slots().healthGoal(),
                    meal.slots().cuisine(), meal.slots().taste(), meal.slots().convenience(),
                    meal.facts().price(), meal.facts().proteinG(), meal.facts().calories(), meal.facts().allergens());
        }
    }

    /**
     * Labeled traces that are not in "cases".
     *
     * @param notConfirmed the constraints were not confirmed by a person
     * @param otherLibrary the chat used the other meal library
     * @param unusable     the chat or the user's message is not stored
     */
    public record Skipped(int notConfirmed, int otherLibrary, int unusable) {
    }
}
