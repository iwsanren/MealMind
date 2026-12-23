package com.mealmind.service.evaluation;

import com.mealmind.dto.evaluation.EvaluationComparison;
import com.mealmind.dto.evaluation.EvaluationComparison.ArmComparison;
import com.mealmind.dto.evaluation.EvaluationComparison.ArmTotals;
import com.mealmind.dto.evaluation.EvaluationComparison.CaseFailures;
import com.mealmind.dto.evaluation.EvaluationComparison.CaseSets;
import com.mealmind.dto.evaluation.EvaluationComparison.MetricComparison;
import com.mealmind.dto.evaluation.EvaluationComparison.NoiseTest;
import com.mealmind.dto.evaluation.EvaluationComparison.RunInfo;
import com.mealmind.dto.evaluation.EvaluationComparison.Verdict;
import com.mealmind.dto.evaluation.EvaluationRun;
import com.mealmind.dto.evaluation.EvaluationRun.MetricDefinition;
import com.mealmind.dto.evaluation.LatencyMeasurement;
import com.mealmind.exception.MealException;
import com.mealmind.service.evaluation.EvaluationRunSource.ScoredRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Compares two runs. The descriptive numbers are computed here from the stored rows. The noise test is not repeated in
 * Java: its bootstrap depends on Python's random numbers, and two implementations would sooner or later disagree. It is
 * read from the file compare_runs.py saved, and used only when that file's counts and rates equal the ones computed
 * here.
 */
@Service
public class EvaluationComparisonService {

    private static final Logger log = LoggerFactory.getLogger(EvaluationComparisonService.class);

    /** The metrics compare_runs.py compares, in its order. */
    static final List<String> METRICS =
            List.of("unsafe", "correct_outcome", "hard_violation", "claim_fail", "false_no_match");
    static final String LATENCY_NOTE = "These runs have no valid latency: they were slowed down on purpose to "
            + "stay under the API rate limit and ran several cases at once, so their durations include waiting.";
    private static final double SAME = 1e-9;

    private final EvaluationService evaluations;
    private final EvaluationReportFiles reports;

    EvaluationComparisonService(EvaluationService evaluations, EvaluationReportFiles reports) {
        this.evaluations = evaluations;
        this.reports = reports;
    }

    public List<LatencyMeasurement> listLatency() {
        return reports.listLatency();
    }

    public EvaluationComparison compare(String baseId, String runId) {
        EvaluationRun base = evaluations.getRun(baseId);
        EvaluationRun run = evaluations.getRun(runId);
        if (baseId.equals(runId)) {
            throw new MealException("base and run must be two different runs");
        }
        List<ScoredRow> baseRows = evaluations.listRows(baseId);
        List<ScoredRow> runRows = evaluations.listRows(runId);
        Set<String> inBoth = caseIds(baseRows);
        inBoth.retainAll(caseIds(runRows));
        List<MetricDefinition> metrics = METRICS.stream().flatMap(key -> run.metrics().stream()
                .filter(d -> d.key().equals(key))).toList();

        Optional<SavedComparison> saved = reports.findComparison(baseId, runId);
        String status = saved.isEmpty() ? "NOT_TESTED" : "MISMATCH";
        Set<String> shared = inBoth;
        List<ArmComparison> arms = null;
        if (saved.isPresent() && inBoth.containsAll(saved.get().sharedCases())) {
            Set<String> savedCases = new TreeSet<>(saved.get().sharedCases());
            List<ArmComparison> tested = arms(run, metrics, baseRows, runRows, savedCases, saved.get());
            if (agrees(saved.get(), tested)) {
                status = "TESTED";
                shared = savedCases;
                arms = tested;
            }
        }
        if (arms == null) {
            arms = arms(run, metrics, baseRows, runRows, shared, null);
        }
        if ("MISMATCH".equals(status)) {
            log.warn("the saved comparison of {} and {} does not match the stored runs; its verdicts are not shown",
                    baseId, runId);
        }
        boolean sameKind = base.dataKind().equals(run.dataKind());
        EvaluationRun stated = sameKind || !"synthetic".equals(run.dataKind()) ? run : base;
        return new EvaluationComparison(info(base), info(run), stated.dataKind(), stated.dataNote(),
                new CaseSets(List.copyOf(shared), without(caseIds(baseRows), inBoth), without(caseIds(runRows), inBoth),
                        without(inBoth, shared)),
                new NoiseTest(status, "TESTED".equals(status) ? saved.get().noiseRuns() : List.of()),
                metrics, arms, LATENCY_NOTE);
    }

    private static RunInfo info(EvaluationRun run) {
        return new RunInfo(run.runId(), run.meta().model(), run.meta().promptVersions(), run.meta().cases(),
                run.meta().repeats());
    }

    private static Set<String> caseIds(List<ScoredRow> rows) {
        return rows.stream().map(ScoredRow::caseId).collect(Collectors.toCollection(TreeSet::new));
    }

    private static List<String> without(Set<String> all, Set<String> removed) {
        return all.stream().filter(id -> !removed.contains(id)).toList();
    }

    // ---- numbers ----

    private static List<ArmComparison> arms(EvaluationRun run, List<MetricDefinition> metrics, List<ScoredRow> baseRows,
                                            List<ScoredRow> runRows, Set<String> cases, SavedComparison saved) {
        List<ArmComparison> arms = new ArrayList<>();
        for (EvaluationRun.ArmResult arm : run.arms()) {
            List<ScoredRow> base = inScope(baseRows, arm.id(), cases);
            List<ScoredRow> next = inScope(runRows, arm.id(), cases);
            if (base.isEmpty() || next.isEmpty()) {
                continue;
            }
            Map<String, SavedComparison.Metric> tested = saved == null || !saved.arms().containsKey(arm.id())
                    ? Map.of() : saved.arms().get(arm.id()).metrics();
            arms.add(new ArmComparison(arm.id(), arm.label(), totals(base), totals(next),
                    metrics.stream().map(m -> compare(m, base, next, tested.get(m.key()))).toList()));
        }
        return arms;
    }

    private static List<ScoredRow> inScope(List<ScoredRow> rows, String arm, Set<String> cases) {
        return rows.stream().filter(r -> arm.equals(r.arm()) && cases.contains(r.caseId())).toList();
    }

    private static ArmTotals totals(List<ScoredRow> rows) {
        Map<String, Integer> statuses = new TreeMap<>();
        rows.forEach(r -> statuses.merge(String.valueOf(r.status()), 1, Integer::sum));
        return new ArmTotals(rows.size(), statuses, rows.stream().mapToDouble(ScoredRow::costUsd).average().orElse(0),
                rows.stream().mapToInt(ScoredRow::llmCalls).average().orElse(0));
    }

    private static MetricComparison compare(MetricDefinition metric, List<ScoredRow> base, List<ScoredRow> next,
                                            SavedComparison.Metric tested) {
        double baseRate = rate(base, metric.key());
        double runRate = rate(next, metric.key());
        return new MetricComparison(metric.key(), count(base, metric.key()), baseRate, count(next, metric.key()),
                runRate, runRate - baseRate, tested == null ? null : verdict(metric, tested),
                failures(metric, base, next));
    }

    private static int count(List<ScoredRow> rows, String metric) {
        return (int) rows.stream().filter(r -> r.flags().contains(metric)).count();
    }

    /** The mean of the per-case rates: every case weighs the same, however often it was repeated. */
    private static double rate(List<ScoredRow> rows, String metric) {
        return byCase(rows).values().stream()
                .mapToDouble(repeats -> (double) count(repeats, metric) / repeats.size()).average().orElse(0);
    }

    private static Map<String, List<ScoredRow>> byCase(List<ScoredRow> rows) {
        return rows.stream().collect(Collectors.groupingBy(ScoredRow::caseId, TreeMap::new, Collectors.toList()));
    }

    private static Verdict verdict(MetricDefinition metric, SavedComparison.Metric tested) {
        boolean rose = tested.runRate() > tested.baseRate();
        String outcome = !tested.visible() ? "NO_VISIBLE_DIFFERENCE" : switch (metric.goal()) {
            case "lower_is_better" -> rose ? "WORSE" : "BETTER";
            case "higher_is_better" -> rose ? "BETTER" : "WORSE";
            default -> "CHANGED";
        };
        return new Verdict(outcome, tested.noise(), tested.ciLow(), tested.ciHigh());
    }

    private static List<CaseFailures> failures(MetricDefinition metric, List<ScoredRow> base, List<ScoredRow> next) {
        boolean flagIsGood = "higher_is_better".equals(metric.goal());
        Map<String, List<ScoredRow>> baseByCase = byCase(base);
        Map<String, List<ScoredRow>> nextByCase = byCase(next);
        List<CaseFailures> list = new ArrayList<>();
        for (Map.Entry<String, List<ScoredRow>> entry : baseByCase.entrySet()) {
            List<ScoredRow> nextRepeats = nextByCase.getOrDefault(entry.getKey(), List.of());
            List<Integer> baseFailed = failed(entry.getValue(), metric.key(), flagIsGood);
            List<Integer> runFailed = failed(nextRepeats, metric.key(), flagIsGood);
            if (!baseFailed.isEmpty() || !runFailed.isEmpty()) {
                list.add(new CaseFailures(entry.getKey(), entry.getValue().size(), baseFailed, nextRepeats.size(),
                        runFailed));
            }
        }
        return list;
    }

    private static List<Integer> failed(List<ScoredRow> repeats, String metric, boolean flagIsGood) {
        return repeats.stream().filter(r -> r.flags().contains(metric) != flagIsGood).map(ScoredRow::repeat).sorted()
                .toList();
    }

    // ---- does the saved test describe these rows? ----

    private static boolean agrees(SavedComparison saved, List<ArmComparison> arms) {
        Collection<String> ids = arms.stream().map(ArmComparison::id).toList();
        return saved.arms().keySet().equals(Set.copyOf(ids)) && arms.stream().allMatch(arm -> {
            SavedComparison.Arm savedArm = saved.arms().get(arm.id());
            return savedArm.baseRuns() == arm.base().runs() && savedArm.runRuns() == arm.run().runs()
                    && arm.metrics().stream().allMatch(m -> agrees(savedArm.metrics().get(m.key()), m));
        });
    }

    private static boolean agrees(SavedComparison.Metric saved, MetricComparison own) {
        return saved != null && saved.baseCount() == own.baseCount() && saved.runCount() == own.runCount()
                && Math.abs(saved.baseRate() - own.baseRate()) < SAME
                && Math.abs(saved.runRate() - own.runRate()) < SAME;
    }
}
