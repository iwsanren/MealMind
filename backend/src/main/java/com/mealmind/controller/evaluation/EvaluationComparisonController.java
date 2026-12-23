package com.mealmind.controller.evaluation;

import com.mealmind.dto.evaluation.EvaluationComparison;
import com.mealmind.dto.evaluation.LatencyMeasurement;
import com.mealmind.service.evaluation.EvaluationComparisonService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Read-only and public like the other evaluation endpoints: the results come from synthetic data. */
@RestController
@RequestMapping("/api/v1/evaluations")
public class EvaluationComparisonController {

    private final EvaluationComparisonService comparisonService;

    EvaluationComparisonController(EvaluationComparisonService comparisonService) {
        this.comparisonService = comparisonService;
    }

    @GetMapping("/compare")
    public EvaluationComparison compare(@RequestParam String base, @RequestParam String run) {
        return comparisonService.compare(base, run);
    }

    @GetMapping("/latency")
    public List<LatencyMeasurement> latency() {
        return comparisonService.listLatency();
    }
}
