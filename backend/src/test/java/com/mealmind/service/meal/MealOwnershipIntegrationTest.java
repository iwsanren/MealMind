package com.mealmind.service.meal;

import com.mealmind.dto.meal.MealRequest;
import com.mealmind.exception.MealException;
import com.mealmind.model.MealItem;
import com.mealmind.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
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
@Import(TestUsers.class)
@Transactional
class MealOwnershipIntegrationTest {

    // Fresh accounts, so no real or seed data belongs to them.
    private long owner;
    private long other;

    @Autowired
    private TestUsers users;

    @Autowired
    private MealService mealService;

    private MealItem ownersMeal;

    private static MealRequest request(String name) {
        return new MealRequest(name, List.of("Lunch"), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), null, null, null, null);
    }

    @BeforeEach
    void seed() {
        owner = users.create();
        other = users.create();
        ownersMeal = mealService.createPersonalMeal(owner, request("Owner's noodles"));
    }

    @Test
    void anotherUserCannotEditTheMealAndItStaysUnchanged() {
        assertThatThrownBy(() -> mealService.updatePersonalMeal(other, ownersMeal.id(), request("Hijacked")))
                .isInstanceOf(MealException.class).hasMessageContaining("not found or not editable");

        assertThat(mealService.findPersonalMeals(owner)).extracting(MealItem::name)
                .containsExactly("Owner's noodles");
    }

    @Test
    void anotherUserCannotDeleteTheMealAndItIsStillThere() {
        assertThatThrownBy(() -> mealService.deletePersonalMeal(other, ownersMeal.id()))
                .isInstanceOf(MealException.class).hasMessageContaining("not found or not deletable");

        assertThat(mealService.findPersonalMeals(owner)).hasSize(1);
    }

    @Test
    void anotherUserDoesNotSeeTheMealByIdOrInTheirList() {
        assertThat(mealService.findAccessibleMeals(List.of(ownersMeal.id()), other)).isEmpty();
        assertThat(mealService.findPersonalMeals(other)).isEmpty();
        assertThat(mealService.findAccessibleMeals(List.of(ownersMeal.id()), owner))
                .extracting(MealItem::id).containsExactly(ownersMeal.id());
    }

    @Test
    void theOwnerCanEditAndThenDeleteTheMeal() {
        MealItem edited = mealService.updatePersonalMeal(owner, ownersMeal.id(), request("Owner's better noodles"));

        assertThat(edited.id()).isEqualTo(ownersMeal.id());
        assertThat(edited.name()).isEqualTo("Owner's better noodles");

        mealService.deletePersonalMeal(owner, ownersMeal.id());

        assertThat(mealService.findPersonalMeals(owner)).isEmpty();
    }
}
