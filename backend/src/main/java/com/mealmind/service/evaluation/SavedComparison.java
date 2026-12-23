package com.mealmind.service.evaluation;

import java.util.List;
import java.util.Map;

/** One file of results/comparisons: what evaluation/compare_runs.py --json computed for a base run and a new run. */
record SavedComparison(List<String> noiseRuns, List<String> sharedCases, Map<String, Arm> arms) {

    record Arm(int baseRuns, int runRuns, Map<String, Metric> metrics) {
    }

    record Metric(int baseCount, int runCount, double baseRate, double runRate, double noise, double ciLow,
                  double ciHigh, boolean visible) {
    }
}
