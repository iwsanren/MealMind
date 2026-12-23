package com.mealmind.dto.evaluation;

import java.util.List;

/**
 * One output of evaluation/run_latency.py: the only durations that are latency. The evaluation runs themselves are
 * paced and run in parallel, so their durations include waiting.
 */
public record LatencyMeasurement(String id, String measuredAt, String model, String agentPrompt, String dataKind,
                                 List<ArmLatency> arms) {

    public LatencyMeasurement {
        arms = List.copyOf(arms);
    }

    /**
     * Milliseconds are null when no run counted.
     *
     * @param counted       runs that never waited and did not fail; the numbers below are about these
     * @param leftOutWaited runs left out because they waited for the token budget or after a rate limit
     */
    public record ArmLatency(String id, int runs, int counted, int leftOutWaited, int leftOutError, Double p50Ms,
                             Double p50CiLowMs, Double p50CiHighMs, Double p95Ms, Double p95CiLowMs,
                             Double p95CiHighMs, Double maxMs, Integer over30s) {
    }
}
