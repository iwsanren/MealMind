package com.mealmind.service.meal;

import com.mealmind.dto.meal.MealRequest;
import com.mealmind.enums.SourceMode;
import com.mealmind.model.MealItem;
import com.mealmind.model.SlotBundle;
import com.mealmind.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real-MySQL test of the hard-constraint SQL in MealMapper.search: budget and
 * allergen filters must run in SQL and must fail closed on unknown (NULL)
 * values. Needs the same database as the other integration tests; every row is
 * rolled back at the end of each test.
 */
@SpringBootTest
@Import(TestUsers.class)
@Transactional
class MealSearchSqlIntegrationTest {

    // A fresh account, so only this test's rows are visible to the PERSONAL search.
    private long user;

    @Autowired
    private TestUsers users;

    @Autowired
    private MealService mealService;

    @BeforeEach
    void seed() {
        user = users.create();
        create("cheap-no-allergens", "8.00", List.of());
        create("exactly-15", "15.00", List.of("milk"));
        create("pricey-shellfish", "22.00", List.of("shellfish", "wheat"));
        create("cheap-shellfish", "9.00", List.of("shellfish"));
        create("unknown-price", null, List.of());
        create("unknown-allergens", "7.00", null);
    }

    private void create(String name, String price, List<String> allergens) {
        mealService.createPersonalMeal(user, new MealRequest(name, List.of("Lunch"), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(),
                price == null ? null : new BigDecimal(price), null, null, allergens));
    }

    private List<String> search(BigDecimal maxPrice, List<String> excludeAllergens) {
        return mealService.search(SourceMode.PERSONAL, user, SlotBundle.empty(), maxPrice, excludeAllergens)
                .stream().map(MealItem::name).toList();
    }

    @Test
    void noConstraintsReturnsEverything() {
        assertThat(search(null, List.of())).hasSize(6);
    }

    @Test
    void budgetIsInclusiveAndUnknownPriceFailsClosed() {
        assertThat(search(new BigDecimal("15.00"), List.of()))
                .containsExactlyInAnyOrder("cheap-no-allergens", "exactly-15", "cheap-shellfish", "unknown-allergens")
                .doesNotContain("pricey-shellfish", "unknown-price");
    }

    @Test
    void allergenFilterExcludesMatchesAndUnknownAllergens() {
        assertThat(search(null, List.of("shellfish")))
                .containsExactlyInAnyOrder("cheap-no-allergens", "exactly-15", "unknown-price")
                .doesNotContain("pricey-shellfish", "cheap-shellfish", "unknown-allergens");
    }

    private List<BigDecimal> higherBudgets(String mealTime, String maxPrice, String ceiling, List<String> allergens,
                                           List<Long> excludeIds) {
        return mealService.suggestHigherBudgets(SourceMode.PERSONAL, user, List.of(mealTime), new BigDecimal(maxPrice),
                new BigDecimal(ceiling), allergens, excludeIds);
    }

    private static BigDecimal[] amounts(int... values) {
        return java.util.Arrays.stream(values).mapToObj(BigDecimal::valueOf).toArray(BigDecimal[]::new);
    }

    @Test
    void suggestedBudgetsAreTheCheapestAmountsAboveTheCurrentOne() {
        assertThat(higherBudgets("Lunch", "3", "1000", List.of(), List.of()))
                .usingElementComparator(BigDecimal::compareTo).containsExactly(amounts(7, 8, 9));
        // strictly above: raising 8 to 8 would change nothing
        assertThat(higherBudgets("Lunch", "8.00", "1000", List.of(), List.of()))
                .usingElementComparator(BigDecimal::compareTo).containsExactly(amounts(9, 15, 22));
    }

    @Test
    void suggestedBudgetsAreRoundedUpSoThatTheMealReallyFits() {
        create("ten-something", "10.20", List.of());
        create("almost-eleven", "10.80", List.of());
        assertThat(higherBudgets("Lunch", "9", "14", List.of(), List.of()))
                .usingElementComparator(BigDecimal::compareTo).containsExactly(amounts(11));
    }

    @Test
    void suggestedBudgetsRespectAllergensMealTimeTheCeilingAndMealsToSkip() {
        assertThat(higherBudgets("Lunch", "3", "1000", List.of("shellfish"), List.of()))     // 7: allergens unknown
                .usingElementComparator(BigDecimal::compareTo).containsExactly(amounts(8, 15));
        assertThat(higherBudgets("Lunch", "9", "20", List.of(), List.of()))
                .usingElementComparator(BigDecimal::compareTo).containsExactly(amounts(15));
        assertThat(higherBudgets("Dinner", "3", "1000", List.of(), List.of())).isEmpty();
        long cheapest = mealService.findPersonalMeals(user).stream()
                .filter(m -> m.name().equals("unknown-allergens")).findFirst().orElseThrow().id();
        assertThat(higherBudgets("Lunch", "3", "1000", List.of(), List.of(cheapest)))
                .usingElementComparator(BigDecimal::compareTo).containsExactly(amounts(8, 9, 15));
    }

    @Test
    void suggestedBudgetsForThePublicLibraryIgnorePersonalMeals() {
        List<BigDecimal> found = mealService.suggestHigherBudgets(SourceMode.PUBLIC, user, List.of(),
                new BigDecimal("0.01"), new BigDecimal("1000"), List.of(), List.of());
        create("nearly-free", "0.50", List.of());
        assertThat(mealService.suggestHigherBudgets(SourceMode.PUBLIC, user, List.of(), new BigDecimal("0.01"),
                new BigDecimal("1000"), List.of(), List.of())).isEqualTo(found);
    }

    @Test
    void constraintsCombine() {
        assertThat(search(new BigDecimal("15.00"), List.of("shellfish")))
                .containsExactlyInAnyOrder("cheap-no-allergens", "exactly-15");
    }

    @Test
    void emptyAllergenListMeansKnownSafeNotUnknown() {
        assertThat(search(null, List.of("milk", "wheat")))
                .contains("cheap-no-allergens", "unknown-price")
                .doesNotContain("exactly-15", "pricey-shellfish");
    }
}
