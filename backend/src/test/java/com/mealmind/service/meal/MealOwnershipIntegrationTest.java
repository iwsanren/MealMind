package com.mealmind.service.meal;

import com.mealmind.dto.meal.MealRequest;
import com.mealmind.exception.MealException;
import com.mealmind.model.MealItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real-MySQL test of ownership: a user cannot edit, delete or see another user's personal meal. The rule lives
 * in the SQL (owner_user_id in the WHERE clause), so a mocked mapper could not prove it. Every row is rolled back
 * at the end of each test, so nothing is left in the development database.
 */
@SpringBootTest
@Transactional
class MealOwnershipIntegrationTest {

    // User ids no real or seed data uses.
    private static final long OWNER = 987_654_331L;
    private static final long OTHER = 987_654_332L;

    @Autowired
    private MealService mealService;

    private MealItem ownersMeal;

    private static MealRequest request(String name) {
        return new MealRequest(name, List.of("Lunch"), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), null, null, null, null);
    }

    @BeforeEach
    void seed() {
        ownersMeal = mealService.createPersonalMeal(OWNER, request("Owner's noodles"));
    }

    @Test
    void anotherUserCannotEditTheMealAndItStaysUnchanged() {
        assertThatThrownBy(() -> mealService.updatePersonalMeal(OTHER, ownersMeal.id(), request("Hijacked")))
                .isInstanceOf(MealException.class).hasMessageContaining("not found or not editable");

        assertThat(mealService.findPersonalMeals(OWNER)).extracting(MealItem::name)
                .containsExactly("Owner's noodles");
    }

    @Test
    void anotherUserCannotDeleteTheMealAndItIsStillThere() {
        assertThatThrownBy(() -> mealService.deletePersonalMeal(OTHER, ownersMeal.id()))
                .isInstanceOf(MealException.class).hasMessageContaining("not found or not deletable");

        assertThat(mealService.findPersonalMeals(OWNER)).hasSize(1);
    }

    @Test
    void anotherUserDoesNotSeeTheMealByIdOrInTheirList() {
        assertThat(mealService.findAccessibleMeals(List.of(ownersMeal.id()), OTHER)).isEmpty();
        assertThat(mealService.findPersonalMeals(OTHER)).isEmpty();
        assertThat(mealService.findAccessibleMeals(List.of(ownersMeal.id()), OWNER))
                .extracting(MealItem::id).containsExactly(ownersMeal.id());
    }

    @Test
    void theOwnerCanEditAndThenDeleteTheMeal() {
        MealItem edited = mealService.updatePersonalMeal(OWNER, ownersMeal.id(), request("Owner's better noodles"));

        assertThat(edited.id()).isEqualTo(ownersMeal.id());
        assertThat(edited.name()).isEqualTo("Owner's better noodles");

        mealService.deletePersonalMeal(OWNER, ownersMeal.id());

        assertThat(mealService.findPersonalMeals(OWNER)).isEmpty();
    }
}
