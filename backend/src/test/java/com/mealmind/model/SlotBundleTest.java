package com.mealmind.model;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SlotBundleTest {

    private static SlotBundle only(int dimension, List<String> values) {
        List<List<String>> lists = new java.util.ArrayList<>(java.util.Collections.nCopies(7, List.<String>of()));
        lists.set(dimension, values);
        return new SlotBundle(lists.get(0), lists.get(1), lists.get(2), lists.get(3), lists.get(4), lists.get(5),
                lists.get(6));
    }

    @Test
    void valuesAreTrimmedDeduplicatedFirstOneWinsAndNullOrBlankEntriesAreDropped() {
        SlotBundle bundle = new SlotBundle(Arrays.asList(" Lunch ", null, "", "  ", "Dinner", "Lunch"),
                null, null, null, null, null, null);

        assertThat(bundle.mealTime()).containsExactly("Lunch", "Dinner");
        assertThat(bundle.mood()).isEmpty();   // null list becomes empty, never null
    }

    @Test
    void normalizedListsCannotBeModified() {
        SlotBundle bundle = new SlotBundle(List.of("Lunch"), null, null, null, null, null, null);

        assertThatThrownBy(() -> bundle.mealTime().add("Dinner")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> bundle.mood().add("Happy")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void emptyBundleIsEmpty() {
        assertThat(SlotBundle.empty().isEmpty()).isTrue();
        assertThat(new SlotBundle(null, null, null, null, null, null, null).isEmpty()).isTrue();
        // a dimension holding only blanks carries no tag either
        assertThat(only(2, List.of(" ", "")).isEmpty()).isTrue();
    }

    @Test
    void aTagInAnySingleDimensionMakesTheBundleNonEmpty() {
        // one dimension at a time, so a bug that ignores one of the seven is caught
        for (int dimension = 0; dimension < 7; dimension++) {
            assertThat(only(dimension, List.of("x")).isEmpty()).as("dimension %d", dimension).isFalse();
        }
    }
}
