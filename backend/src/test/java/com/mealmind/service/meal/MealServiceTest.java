package com.mealmind.service.meal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mealmind.dto.meal.MealRequest;
import com.mealmind.entity.MealItemRow;
import com.mealmind.enums.SourceMode;
import com.mealmind.exception.MealException;
import com.mealmind.mapper.MealMapper;
import com.mealmind.model.MealItem;
import com.mealmind.model.SlotBundle;
import com.mealmind.util.JsonService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Business rules of the personal-meal service with a mocked mapper: what is rejected before any write,
 * what happens when the row does not exist or is not the caller's, and what the search recall passes to SQL.
 * Ownership itself is enforced in SQL and is covered by MealOwnershipIntegrationTest.
 */
class MealServiceTest {

    private final MealMapper mealMapper = mock(MealMapper.class);
    private final MealService mealService = new MealService(mealMapper, new JsonService(new ObjectMapper()));

    private static MealRequest request(String name, List<String> mealTime) {
        return new MealRequest(name, mealTime, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                null, null, null, null);
    }

    private static MealItemRow row(long id, String name, long owner) {
        MealItemRow row = new MealItemRow();
        row.setId(id);
        row.setSourceType("PERSONAL");
        row.setOwnerUserId(owner);
        row.setName(name);
        row.setMealTime("[\"Lunch\"]");
        row.setMood("[]");
        row.setScene("[]");
        row.setHealthGoal("[]");
        row.setCuisine("[]");
        row.setTaste("[]");
        row.setConvenience("[]");
        return row;
    }

    // ---- create / update: validation runs before any write ----

    @Test
    void blankOrMissingNameIsRejectedAndNothingIsWritten() {
        assertThatThrownBy(() -> mealService.createPersonalMeal(1L, request("   ", List.of("Lunch"))))
                .isInstanceOf(MealException.class).hasMessageContaining("name");
        assertThatThrownBy(() -> mealService.createPersonalMeal(1L, request(null, List.of("Lunch"))))
                .isInstanceOf(MealException.class).hasMessageContaining("name");
        verifyNoInteractions(mealMapper);
    }

    @Test
    void aMealWithoutAnyMealTimeTagIsRejected() {
        // null, empty and blank-only lists all collapse to "no meal time" in SlotBundle
        for (List<String> mealTime : Arrays.<List<String>>asList(null, List.of(), List.of(" ", ""))) {
            assertThatThrownBy(() -> mealService.createPersonalMeal(1L, request("Bowl", mealTime)))
                    .isInstanceOf(MealException.class).hasMessageContaining("mealTime");
        }
        verifyNoInteractions(mealMapper);
    }

    @Test
    void createStoresATrimmedNameAsAPersonalMealOwnedByTheCaller() {
        MealItem created = mealService.createPersonalMeal(5L, request("  Noodle bowl  ", List.of("Lunch")));

        ArgumentCaptor<MealItemRow> saved = ArgumentCaptor.forClass(MealItemRow.class);
        verify(mealMapper).insert(saved.capture());
        assertThat(saved.getValue().getName()).isEqualTo("Noodle bowl");
        assertThat(saved.getValue().getSourceType()).isEqualTo("PERSONAL");
        assertThat(saved.getValue().getOwnerUserId()).isEqualTo(5L);
        assertThat(saved.getValue().getMealTime()).isEqualTo("[\"Lunch\"]");
        assertThat(created.name()).isEqualTo("Noodle bowl");
        assertThat(created.sourceType()).isEqualTo(SourceMode.PERSONAL);
    }

    @Test
    void updateOfAMealThatIsMissingOrNotOwnedFailsWithoutReadingItBack() {
        when(mealMapper.updatePersonal(any())).thenReturn(0);   // 0 rows: not found OR somebody else's

        assertThatThrownBy(() -> mealService.updatePersonalMeal(1L, 99L, request("Bowl", List.of("Lunch"))))
                .isInstanceOf(MealException.class).hasMessageContaining("not found or not editable");
        verify(mealMapper, never()).findPersonalById(anyLong(), anyLong());
    }

    @Test
    void updateScopesTheWriteToTheCallerAndReturnsTheStoredMeal() {
        when(mealMapper.updatePersonal(any())).thenReturn(1);
        when(mealMapper.findPersonalById(7L, 1L)).thenReturn(row(7L, "New name", 1L));

        MealItem updated = mealService.updatePersonalMeal(1L, 7L, request(" New name ", List.of("Lunch")));

        ArgumentCaptor<MealItemRow> sent = ArgumentCaptor.forClass(MealItemRow.class);
        verify(mealMapper).updatePersonal(sent.capture());
        assertThat(sent.getValue().getId()).isEqualTo(7L);
        assertThat(sent.getValue().getOwnerUserId()).isEqualTo(1L);
        assertThat(sent.getValue().getName()).isEqualTo("New name");
        assertThat(updated.id()).isEqualTo(7L);
        assertThat(updated.name()).isEqualTo("New name");
    }

    @Test
    void updateWithInvalidInputNeverTouchesTheDatabase() {
        assertThatThrownBy(() -> mealService.updatePersonalMeal(1L, 7L, request("", List.of("Lunch"))))
                .isInstanceOf(MealException.class);
        verifyNoInteractions(mealMapper);
    }

    // ---- delete ----

    @Test
    void deleteOfAMealThatIsMissingOrNotOwnedFails() {
        when(mealMapper.deletePersonal(99L, 1L)).thenReturn(0);

        assertThatThrownBy(() -> mealService.deletePersonalMeal(1L, 99L))
                .isInstanceOf(MealException.class).hasMessageContaining("not found or not deletable");
    }

    @Test
    void deleteOfOwnMealSucceedsAndIsScopedToTheCaller() {
        when(mealMapper.deletePersonal(7L, 1L)).thenReturn(1);

        mealService.deletePersonalMeal(1L, 7L);

        verify(mealMapper).deletePersonal(7L, 1L);
    }

    // ---- reads ----

    @Test
    void noIdsMeansNoMealsAndNoDatabaseCall() {
        assertThat(mealService.findAccessibleMeals(null, 1L)).isEmpty();
        assertThat(mealService.findAccessibleMeals(List.of(), 1L)).isEmpty();
        verify(mealMapper, never()).findAccessibleByIds(anyList(), anyLong());
    }

    @Test
    void accessibleMealsAreMappedAndIdsOfOtherPeoplesMealsAreJustAbsent() {
        // the SQL drops ids the user may not see; the service must not invent entries for them
        when(mealMapper.findAccessibleByIds(List.of(1L, 2L), 9L)).thenReturn(List.of(row(1L, "Mine", 9L)));

        List<MealItem> meals = mealService.findAccessibleMeals(List.of(1L, 2L), 9L);

        assertThat(meals).extracting(MealItem::id).containsExactly(1L);
        assertThat(meals.get(0).slots().mealTime()).containsExactly("Lunch");
    }

    // ---- search recall ----

    @Test
    void searchWithoutSlotsAsksSqlForNoTagFilterAndKeepsMatchScoreAtZero() {
        when(mealMapper.search(eq(false), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                anyInt())).thenReturn(List.of(row(3L, "Public dish", 0L)));

        List<MealItem> found = mealService.search(SourceMode.PUBLIC, 1L, null, new BigDecimal("12.50"), null);

        verify(mealMapper).search(false, 1L, "[]", "[]", "[]", "[]", "[]", "[]", "[]",
                new BigDecimal("12.50"), "[]", 50);
        assertThat(found).hasSize(1);
        assertThat(found.get(0).matchScore()).isZero();
    }

    @Test
    void personalSearchPassesTheTagsAndAllergensToSql() {
        SlotBundle slots = new SlotBundle(List.of("Dinner"), List.of(), List.of(), List.of("Light"),
                List.of(), List.of(), List.of());

        mealService.search(SourceMode.PERSONAL, 4L, slots, null, List.of("peanut"));

        verify(mealMapper).search(true, 4L, "[\"Dinner\"]", "[]", "[]", "[\"Light\"]", "[]", "[]", "[]",
                null, "[\"peanut\"]", 50);
    }
}
