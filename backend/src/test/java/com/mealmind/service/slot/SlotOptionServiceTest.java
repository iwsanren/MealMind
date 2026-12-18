package com.mealmind.service.slot;

import com.mealmind.exception.MealException;
import com.mealmind.mapper.SlotOptionMapper;
import com.mealmind.model.SlotBundle;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The tag dictionary check. Note: nothing calls validate() yet (see the TODO in MealService), so these tests pin
 * the rule down for when it is wired in.
 */
class SlotOptionServiceTest {

    private final SlotOptionMapper mapper = mock(SlotOptionMapper.class);
    private final SlotOptionService service = new SlotOptionService(mapper);

    /** A dictionary in which every dimension offers exactly one tag, named "ok-<dimension>". */
    private void dictionaryWithOneTagPerDimension() {
        for (String name : SlotOptionService.SLOT_NAMES) {
            when(mapper.findEnabledValues(name)).thenReturn(List.of("ok-" + name));
        }
    }

    private static SlotBundle bundleWith(int dimension, String value) {
        List<List<String>> lists = new ArrayList<>(Collections.nCopies(7, List.<String>of()));
        lists.set(dimension, List.of(value));
        return new SlotBundle(lists.get(0), lists.get(1), lists.get(2), lists.get(3), lists.get(4), lists.get(5),
                lists.get(6));
    }

    @Test
    void allOptionsAreListedPerDimensionInTheFixedOrder() {
        dictionaryWithOneTagPerDimension();

        Map<String, List<String>> options = service.findAllOptions();

        assertThat(options.keySet()).containsExactlyElementsOf(SlotOptionService.SLOT_NAMES);
        assertThat(options.get("cuisine")).containsExactly("ok-cuisine");
    }

    @Test
    void anEmptyBundleIsValidBecauseNotFillingADimensionIsAllowed() {
        dictionaryWithOneTagPerDimension();

        assertThatCode(() -> service.validate(SlotBundle.empty())).doesNotThrowAnyException();
    }

    @Test
    void knownTagsInEveryDimensionAreAccepted() {
        dictionaryWithOneTagPerDimension();
        SlotBundle all = new SlotBundle(List.of("ok-mealTime"), List.of("ok-mood"), List.of("ok-scene"),
                List.of("ok-healthGoal"), List.of("ok-cuisine"), List.of("ok-taste"), List.of("ok-convenience"));

        assertThatCode(() -> service.validate(all)).doesNotThrowAnyException();
    }

    @Test
    void anUnknownTagIsRejectedAndTheMessageNamesTheDimensionAndTheTag() {
        dictionaryWithOneTagPerDimension();

        // one dimension at a time, so a dimension that is skipped by validate() is caught
        for (int i = 0; i < SlotOptionService.SLOT_NAMES.size(); i++) {
            String dimension = SlotOptionService.SLOT_NAMES.get(i);
            assertThatThrownBy(() -> service.validate(bundleWith(SlotOptionService.SLOT_NAMES.indexOf(dimension),
                    "bogus")))
                    .as(dimension)
                    .isInstanceOf(MealException.class)
                    .hasMessage("Invalid slot tag: " + dimension + "=bogus");
        }
    }

    @Test
    void aTagIsRejectedWhenItsDimensionHasNoEnabledOptionsAtAll() {
        // mapper returns an empty list for every dimension (nothing enabled)
        assertThatThrownBy(() -> service.validate(bundleWith(0, "Lunch")))
                .isInstanceOf(MealException.class).hasMessageContaining("mealTime=Lunch");
    }
}
