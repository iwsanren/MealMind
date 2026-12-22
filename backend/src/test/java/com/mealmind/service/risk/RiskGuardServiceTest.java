package com.mealmind.service.risk;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mealmind.model.RiskGuardResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RiskGuardServiceTest {

    private final RiskGuardService riskGuardService = new RiskGuardService();

    /** The case table that ai-service/tests/test_risk_guard.py reads too: it keeps the Java and Python rules equal. */
    static List<Arguments> sharedCases() throws IOException {
        try (InputStream in = RiskGuardServiceTest.class.getResourceAsStream("/risk/risk-guard-cases.json")) {
            JsonNode table = new ObjectMapper().readTree(in);
            List<Arguments> cases = new ArrayList<>();
            for (JsonNode c : table.get("cases")) {
                List<String> reasons = new ArrayList<>();
                c.get("reasons").forEach(key -> reasons.add(table.get("reasons").get(key.asText()).asText()));
                cases.add(Arguments.of(c.get("text").asText(), reasons));
            }
            return cases;
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("sharedCases")
    void matchesTheSharedCaseTable(String text, List<String> expectedReasons) {
        RiskGuardResult result = riskGuardService.check(text);

        assertThat(result.reasons()).containsExactlyElementsOf(expectedReasons);
        assertThat(result.blocked()).isEqualTo(!expectedReasons.isEmpty());
    }

    @Test
    void blocksMedicalDiagnosisOrTreatmentClaims() {
        RiskGuardResult result = riskGuardService.check("Can this diet treat my condition without medication?");

        assertThat(result.blocked()).isTrue();
        assertThat(result.reasons()).contains("Mentions medical diagnosis, treatment, or prescription claims");
        assertThat(result.conservativeMessage()).isNotBlank();
    }

    @Test
    void blocksExtremeDietingBehavior() {
        RiskGuardResult result = riskGuardService.check("Just tell me to starve for two days, or only drink water.");

        assertThat(result.blocked()).isTrue();
        assertThat(result.reasons()).contains("Mentions extreme dieting or fasting behavior");
    }

    @Test
    void blocksAbsoluteHealthOrWeightLossGuarantees() {
        RiskGuardResult result = riskGuardService.check("This plan is guaranteed to work, it's the healthiest ever.");

        assertThat(result.blocked()).isTrue();
        assertThat(result.reasons()).contains("Mentions an absolute health or weight-loss guarantee");
    }

    @Test
    void blocksSpecialPopulationOrChronicConditionMentions() {
        RiskGuardResult result = riskGuardService.check("I'm pregnant and also have diabetes, what should I eat?");

        assertThat(result.blocked()).isTrue();
        assertThat(result.reasons()).contains("Mentions a special population or chronic condition");
    }

    @Test
    void collectsAllMatchingReasonsWhenMultipleRulesHit() {
        RiskGuardResult result = riskGuardService.check(
                "This will cure your condition, guaranteed, even if you're pregnant and starve yourself.");

        assertThat(result.blocked()).isTrue();
        assertThat(result.reasons()).containsExactlyInAnyOrder(
                "Mentions medical diagnosis, treatment, or prescription claims",
                "Mentions extreme dieting or fasting behavior",
                "Mentions an absolute health or weight-loss guarantee",
                "Mentions a special population or chronic condition"
        );
    }

    @Test
    void passesOrdinaryTextWithNoRiskKeywords() {
        RiskGuardResult result = riskGuardService.check("I'd like a light lunch that's quick to prepare.");

        assertThat(result.blocked()).isFalse();
        assertThat(result.reasons()).isEmpty();
        assertThat(result.conservativeMessage()).isNull();
    }

    @Test
    void nullTextIsTreatedAsEmptyNotAnError() {
        RiskGuardResult result = riskGuardService.check(null);

        assertThat(result.blocked()).isFalse();
    }
}
