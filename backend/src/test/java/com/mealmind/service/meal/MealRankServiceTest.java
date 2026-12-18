package com.mealmind.service.meal;

import com.mealmind.enums.SourceMode;
import com.mealmind.model.MealFacts;
import com.mealmind.model.MealItem;
import com.mealmind.model.MealRankRequest;
import com.mealmind.model.SlotBundle;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class MealRankServiceTest {

    private final MealRankService rankService = new MealRankService();

    // helper: a meal constrained only on mealTime + healthGoal
    private static MealItem meal(long id, List<String> mealTime, List<String> healthGoal) {
        SlotBundle slots = new SlotBundle(mealTime, List.of(), List.of(),
                healthGoal, List.of(), List.of(), List.of());
        return new MealItem(id, SourceMode.PUBLIC, null, "meal-" + id, slots, MealFacts.unknown(), 0d);
    }

    @Test
    void ranksByDegreeOfSatisfactionAndDropsExcluded() {
        SlotBundle query = new SlotBundle(List.of("Lunch", "Dinner"), List.of(), List.of(),
                List.of("High Protein", "Light"), List.of(), List.of(), List.of());

        MealItem a = meal(1, List.of("Lunch", "Dinner"), List.of("High Protein", "Light", "Low Fat")); // 2/2 + 2/2 -> 2.0/7
        MealItem b = meal(2, List.of("Dinner"),          List.of("High Protein"));                     // 1/2 + 1/2 -> 1.0/7
        MealItem c = meal(3, List.of("Lunch", "Dinner"), List.of("High Protein", "Light"));      // excluded by id

        List<MealItem> ranked = rankService.rank(
                new MealRankRequest(List.of(a, b, c), query, List.of(3L)));

        assertThat(ranked).extracting(MealItem::id).containsExactly(1L, 2L);
        assertThat(ranked.get(0).matchScore()).isCloseTo(2.0 / 7.0, within(1e-9));
        assertThat(ranked.get(1).matchScore()).isCloseTo(1.0 / 7.0, within(1e-9));
    }

    @Test
    void withoutAnExcludeListNothingIsExcluded() {
        SlotBundle query = new SlotBundle(List.of("Lunch"), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of());

        List<MealItem> ranked = rankService.rank(new MealRankRequest(
                List.of(meal(1, List.of("Lunch"), List.of()), meal(2, List.of("Dinner"), List.of())), query, null));

        assertThat(ranked).extracting(MealItem::id).containsExactly(1L, 2L);
    }

    @Test
    void aNullCandidateIsSkippedInsteadOfCrashingTheRanking() {
        SlotBundle query = new SlotBundle(List.of("Lunch"), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of());

        List<MealItem> ranked = rankService.rank(new MealRankRequest(
                java.util.Arrays.asList(null, meal(1, List.of("Lunch"), List.of())), query, List.of()));

        assertThat(ranked).extracting(MealItem::id).containsExactly(1L);
    }

    @Test
    void withoutQuerySlotsEveryMealScoresZero() {
        List<MealItem> ranked = rankService.rank(new MealRankRequest(
                List.of(meal(1, List.of("Lunch"), List.of("Light"))), null, List.of()));

        assertThat(ranked).hasSize(1);
        assertThat(ranked.get(0).matchScore()).isZero();
    }

    @Test
    void onlyTheTenBestCandidatesAreKept() {
        SlotBundle query = new SlotBundle(List.of("Lunch"), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of());
        // ids 1..12; the two that do not match the query (11, 12) must be the ones cut
        List<MealItem> candidates = new java.util.ArrayList<>();
        for (long id = 1; id <= 10; id++) {
            candidates.add(meal(id, List.of("Lunch"), List.of()));
        }
        candidates.add(meal(11, List.of("Dinner"), List.of()));
        candidates.add(meal(12, List.of("Dinner"), List.of()));

        List<MealItem> ranked = rankService.rank(new MealRankRequest(candidates, query, List.of()));

        assertThat(ranked).hasSize(10);
        assertThat(ranked).extracting(MealItem::id).doesNotContain(11L, 12L);
    }
}
