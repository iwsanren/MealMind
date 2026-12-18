package com.mealmind.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mealmind.exception.MealException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JsonServiceTest {

    private final JsonService jsonService = new JsonService(new ObjectMapper());

    @Test
    void aListRoundTripsThroughItsJsonText() {
        String json = jsonService.toJsonArray(List.of("Lunch", "Dinner"));

        assertThat(json).isEqualTo("[\"Lunch\",\"Dinner\"]");
        assertThat(jsonService.fromJsonArray(json)).containsExactly("Lunch", "Dinner");
    }

    @Test
    void nullListBecomesAnEmptyJsonArray() {
        assertThat(jsonService.toJsonArray(null)).isEqualTo("[]");
    }

    @Test
    void nullOrBlankTextBecomesAnEmptyList() {
        assertThat(jsonService.fromJsonArray(null)).isEmpty();
        assertThat(jsonService.fromJsonArray("")).isEmpty();
        assertThat(jsonService.fromJsonArray("   ")).isEmpty();
    }

    @Test
    void textThatIsNotAJsonArrayOfStringsIsAnErrorNotASilentEmptyList() {
        assertThatThrownBy(() -> jsonService.fromJsonArray("{\"a\":1}"))
                .isInstanceOf(MealException.class).hasMessageContaining("parse");
        assertThatThrownBy(() -> jsonService.fromJsonArray("[\"unterminated"))
                .isInstanceOf(MealException.class);
    }
}
