package com.mealmind.controller.evaluation;

import com.mealmind.dto.evaluation.EvaluationComparison;
import com.mealmind.dto.evaluation.EvaluationComparison.CaseSets;
import com.mealmind.dto.evaluation.EvaluationComparison.NoiseTest;
import com.mealmind.dto.evaluation.EvaluationComparison.RunInfo;
import com.mealmind.dto.evaluation.LatencyMeasurement;
import com.mealmind.security.SecurityConfig;
import com.mealmind.service.evaluation.EvaluationComparisonService;
import com.mealmind.service.evaluation.EvaluationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Both controllers are loaded: "compare" and "latency" must not be taken for a run id. No login anywhere. */
@WebMvcTest({EvaluationComparisonController.class, EvaluationController.class})
@Import(SecurityConfig.class)
class EvaluationComparisonControllerTest {

    @Autowired
    MockMvc mockMvc;
    @MockBean
    EvaluationComparisonService comparisonService;
    @MockBean
    EvaluationService evaluationService;

    @Test
    void comparesTwoRuns() throws Exception {
        RunInfo info = new RunInfo("r", "m", Map.of(), 1, 1);
        when(comparisonService.compare("a", "b")).thenReturn(new EvaluationComparison(info, info, "synthetic", "note",
                new CaseSets(List.of("c1"), List.of(), List.of(), List.of()), new NoiseTest("NOT_TESTED", List.of()),
                List.of(), List.of(), "no latency"));

        mockMvc.perform(get("/api/v1/evaluations/compare").param("base", "a").param("run", "b"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.noiseTest.status").value("NOT_TESTED"))
                .andExpect(jsonPath("$.cases.shared[0]").value("c1"));
        verifyNoInteractions(evaluationService);
    }

    @Test
    void bothRunsMustBeNamed() throws Exception {
        mockMvc.perform(get("/api/v1/evaluations/compare").param("base", "a")).andExpect(status().isBadRequest());
    }

    @Test
    void listsLatencyMeasurements() throws Exception {
        when(comparisonService.listLatency()).thenReturn(List.of(new LatencyMeasurement("latency-1", null, "m", "v6",
                "synthetic", List.of())));
        mockMvc.perform(get("/api/v1/evaluations/latency"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value("latency-1"));
        verifyNoInteractions(evaluationService);
    }
}
