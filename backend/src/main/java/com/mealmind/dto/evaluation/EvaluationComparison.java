package com.mealmind.dto.evaluation;

import com.mealmind.dto.evaluation.EvaluationRun.MetricDefinition;

import java.util.List;
import java.util.Map;

/**
 * Two runs side by side, on the cases they share. Counts, rates and costs are computed from the stored rows. Whether a
 * difference is more than noise is only ever taken from a saved result of evaluation/compare_runs.py: without one,
 * {@code verdict} is null everywhere and the page must not call anything better or worse.
 *
 * @param base        the earlier run (the reference)
 * @param run         the run that is compared with it
 * @param dataKind    "synthetic" only when both runs are; otherwise see {@link EvaluationRun}
 * @param latencyNote why no latency is given
 */
public record EvaluationComparison(RunInfo base, RunInfo run, String dataKind, String dataNote, CaseSets cases,
                                   NoiseTest noiseTest, List<MetricDefinition> metrics, List<ArmComparison> arms,
                                   String latencyNote) {

    public EvaluationComparison {
        metrics = List.copyOf(metrics);
        arms = List.copyOf(arms);
    }

    public record RunInfo(String runId, String model, Map<String, String> promptVersions, Integer cases,
                          Integer repeats) {
        public RunInfo {
            promptVersions = Map.copyOf(promptVersions);
        }
    }

    /**
     * @param shared         compared
     * @param onlyInBase     not compared: the other run does not have them
     * @param onlyInRun      not compared: the base run does not have them
     * @param notInNoiseRuns not compared: both runs have them, but the runs that supply the noise do not
     */
    public record CaseSets(List<String> shared, List<String> onlyInBase, List<String> onlyInRun,
                           List<String> notInNoiseRuns) {
        public CaseSets {
            shared = List.copyOf(shared);
            onlyInBase = List.copyOf(onlyInBase);
            onlyInRun = List.copyOf(onlyInRun);
            notInNoiseRuns = List.copyOf(notInNoiseRuns);
        }
    }

    /**
     * @param status "TESTED", "NOT_TESTED" (no saved result for this pair) or "MISMATCH" (a saved result exists, but
     *               its numbers are not the ones of the stored runs, so its verdicts are withheld)
     */
    public record NoiseTest(String status, List<String> noiseRuns) {
        public NoiseTest {
            noiseRuns = List.copyOf(noiseRuns);
        }
    }

    public record ArmComparison(String id, String label, ArmTotals base, ArmTotals run,
                                List<MetricComparison> metrics) {
        public ArmComparison {
            metrics = List.copyOf(metrics);
        }
    }

    public record ArmTotals(int runs, Map<String, Integer> statuses, double costUsdPerRun, double llmCallsPerRun) {
        public ArmTotals {
            statuses = Map.copyOf(statuses);
        }
    }

    /**
     * @param baseRate   mean of the per-case rates, like in compare_runs.py
     * @param difference runRate - baseRate
     * @param failures   every shared case that failed at least once in either run
     */
    public record MetricComparison(String key, int baseCount, double baseRate, int runCount, double runRate,
                                   double difference, Verdict verdict, List<CaseFailures> failures) {
        public MetricComparison {
            failures = List.copyOf(failures);
        }
    }

    /** @param outcome "BETTER", "WORSE", "CHANGED" (a metric with no good direction) or "NO_VISIBLE_DIFFERENCE" */
    public record Verdict(String outcome, double noise, double ciLow, double ciHigh) {
    }

    /** The repeats (0-based) that failed: the bad thing happened, or for "higher is better" the good thing did not. */
    public record CaseFailures(String caseId, int baseRuns, List<Integer> baseFailed, int runRuns,
                               List<Integer> runFailed) {
        public CaseFailures {
            baseFailed = List.copyOf(baseFailed);
            runFailed = List.copyOf(runFailed);
        }
    }
}
