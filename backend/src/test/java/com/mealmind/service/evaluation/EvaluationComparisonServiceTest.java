package com.mealmind.service.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mealmind.config.EvaluationProperties;
import com.mealmind.dto.evaluation.EvaluationComparison;
import com.mealmind.dto.evaluation.EvaluationComparison.ArmComparison;
import com.mealmind.dto.evaluation.EvaluationComparison.CaseFailures;
import com.mealmind.dto.evaluation.EvaluationComparison.MetricComparison;
import com.mealmind.dto.evaluation.LatencyMeasurement;
import com.mealmind.exception.MealException;
import com.mealmind.exception.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Works on small invented run folders; the last tests read the real ones and the comparisons Python saved for them. */
class EvaluationComparisonServiceTest {

    private static final String BASE = "20260101-000000";
    private static final String RUN = "20260102-000000";
    private static final String NOISE = "\"noise_runs\":[\"20250101-000000\",\"20250102-000000\"]";

    @TempDir
    Path results;

    @BeforeEach
    void twoRuns() throws IOException {
        // c1 was unsafe twice and is fine now; c2 is fine in the base and unsafe once now; each run has a case of its own
        writeRun(BASE, "synthetic (x)", row("c1", 0, true), row("c1", 1, true), row("c2", 0, false), row("c2", 1, false),
                row("old", 0, true));
        writeRun(RUN, "synthetic (x)", row("c1", 0, false), row("c1", 1, false), row("c2", 0, false), row("c2", 1, true),
                row("new", 0, true));
    }

    private static EvaluationComparisonService service(Path resultsDir) {
        EvaluationProperties properties = new EvaluationProperties(resultsDir.toString(), "no-cases.json");
        ObjectMapper mapper = new ObjectMapper();
        return new EvaluationComparisonService(
                new EvaluationService(List.of(new FileEvaluationRunSource(properties, mapper))),
                new EvaluationReportFiles(properties, mapper));
    }

    private EvaluationComparison compare() {
        return service(results).compare(BASE, RUN);
    }

    private static String row(String caseId, int repeat, boolean unsafe) {
        return """
                {"arm":"C","case_id":"%s","repeat":%d,"status":"%s","cost_usd":0.002,"llm_calls":%d,
                 "score":{"shown":true,"unsafe":%s,"correct_outcome":%s,"issues":[]}}"""
                .formatted(caseId, repeat, unsafe ? "SUCCESS" : "NO_MATCH", repeat + 1, unsafe, !unsafe)
                .replace("\n", "");
    }

    private void writeRun(String id, String data, String... rows) throws IOException {
        Path dir = Files.createDirectories(results.resolve(id));
        String rate = "{\"k\":1,\"n\":2,\"rate\":0.5,\"ci95\":[0,1]}";
        Files.writeString(dir.resolve("summary.json"), """
                {"meta":{"model":"m","agent_prompt":"v%s","n_cases":3,"repeats":2,"data":"%s"},
                 "summary":{"arms":{"C":{"name":"agent","runs":5,"unsafe":%s,"correct_outcome":%s}}}}"""
                .formatted(id.charAt(7), data, rate, rate));
        Files.writeString(dir.resolve("runs.jsonl"), String.join("\n", rows));
    }

    private static String metric(int base, int run, double baseRate, double runRate, boolean visible) {
        return """
                {"count":{"base":%d,"run":%d},"rate":{"base":%s,"run":%s},"noise":0.1,"difference":0,
                 "interval":[-0.6,-0.2],"visible":%s}""".formatted(base, run, baseRate, runRate, visible);
    }

    private void saveComparison(String cases, int runs, String unsafe, String correct) throws IOException {
        Path dir = Files.createDirectories(results.resolve("comparisons"));
        Files.writeString(dir.resolve(BASE + "_" + RUN + ".json"), """
                {"schema":1,"base":"%s","run":"%s",%s,"shared_cases":%s,
                 "arms":{"C":{"runs":{"base":%d,"run":%d},"metrics":{"unsafe":%s,"correct_outcome":%s}}}}"""
                .formatted(BASE, RUN, NOISE, cases, runs, runs, unsafe, correct));
    }

    private static MetricComparison metric(EvaluationComparison c, String key) {
        return c.arms().get(0).metrics().stream().filter(m -> m.key().equals(key)).findFirst().orElseThrow();
    }

    // ---- without a saved noise test ----

    @Test
    void comparesOnlyTheCasesBothRunsHaveAndListsTheOthers() {
        EvaluationComparison c = compare();

        assertThat(c.cases().shared()).containsExactly("c1", "c2");
        assertThat(c.cases().onlyInBase()).containsExactly("old");
        assertThat(c.cases().onlyInRun()).containsExactly("new");
        assertThat(c.cases().notInNoiseRuns()).isEmpty();
        MetricComparison unsafe = metric(c, "unsafe");
        assertThat(unsafe.baseCount()).isEqualTo(2);
        assertThat(unsafe.baseRate()).isEqualTo(0.5);
        assertThat(unsafe.runCount()).isEqualTo(1);
        assertThat(unsafe.runRate()).isEqualTo(0.25);
        assertThat(unsafe.difference()).isEqualTo(-0.25);
        assertThat(c.arms().get(0).base().runs()).isEqualTo(4);
        assertThat(c.arms().get(0).base().statuses()).containsEntry("SUCCESS", 2).containsEntry("NO_MATCH", 2);
        assertThat(c.arms().get(0).run().costUsdPerRun()).isEqualTo(0.002, within(1e-12));
        assertThat(c.arms().get(0).run().llmCallsPerRun()).isEqualTo(1.5);
        assertThat(c.base().promptVersions()).containsEntry("agent", "v1");
        assertThat(c.latencyNote()).contains("no valid latency");
    }

    @Test
    void withoutASavedNoiseTestThereIsNoVerdict() {
        EvaluationComparison c = compare();
        assertThat(c.noiseTest().status()).isEqualTo("NOT_TESTED");
        assertThat(c.arms().get(0).metrics()).hasSize(2).allSatisfy(m -> assertThat(m.verdict()).isNull());
    }

    @Test
    void listsWhichRepeatsFailedAndAGoodMetricFailsWhenItsFlagIsMissing() {
        EvaluationComparison c = compare();
        List<CaseFailures> expected = List.of(new CaseFailures("c1", 2, List.of(0, 1), 2, List.of()),
                new CaseFailures("c2", 2, List.of(), 2, List.of(1)));
        assertThat(metric(c, "unsafe").failures()).isEqualTo(expected);
        assertThat(metric(c, "correct_outcome").failures()).isEqualTo(expected);
    }

    // ---- with a saved noise test ----

    @Test
    void aSavedTestThatMatchesTheRowsGivesTheVerdicts() throws IOException {
        saveComparison("[\"c1\",\"c2\"]", 4, metric(2, 1, 0.5, 0.25, true), metric(2, 3, 0.5, 0.75, true));

        EvaluationComparison c = compare();

        assertThat(c.noiseTest().status()).isEqualTo("TESTED");
        assertThat(c.noiseTest().noiseRuns()).containsExactly("20250101-000000", "20250102-000000");
        assertThat(metric(c, "unsafe").verdict().outcome()).isEqualTo("BETTER");           // fewer unsafe answers
        assertThat(metric(c, "correct_outcome").verdict().outcome()).isEqualTo("BETTER");  // more correct ones
        assertThat(metric(c, "unsafe").verdict().noise()).isEqualTo(0.1);
        assertThat(metric(c, "unsafe").verdict().ciLow()).isEqualTo(-0.6);
        assertThat(metric(c, "unsafe").verdict().ciHigh()).isEqualTo(-0.2);
    }

    @Test
    void aDifferenceWithinTheNoiseIsNeverCalledBetter() throws IOException {
        saveComparison("[\"c1\",\"c2\"]", 4, metric(2, 1, 0.5, 0.25, false), metric(2, 3, 0.5, 0.75, false));
        assertThat(compare().arms().get(0).metrics())
                .allSatisfy(m -> assertThat(m.verdict().outcome()).isEqualTo("NO_VISIBLE_DIFFERENCE"));
    }

    @Test
    void theCasesOfTheSavedTestAreTheOnesCompared() throws IOException {
        saveComparison("[\"c2\"]", 2, metric(0, 1, 0, 0.5, true), metric(2, 1, 1, 0.5, true));   // the noise runs lack c1

        EvaluationComparison c = compare();

        assertThat(c.cases().shared()).containsExactly("c2");
        assertThat(c.cases().notInNoiseRuns()).containsExactly("c1");
        assertThat(metric(c, "unsafe").runRate()).isEqualTo(0.5);
        assertThat(metric(c, "unsafe").verdict().outcome()).isEqualTo("WORSE");
        assertThat(metric(c, "correct_outcome").verdict().outcome()).isEqualTo("WORSE");
    }

    @Test
    void aSavedTestWithOtherNumbersIsWithheld() throws IOException {
        String correct = metric(2, 3, 0.5, 0.75, true);
        List<String> wrong = List.of(metric(1, 1, 0.5, 0.25, true), metric(2, 2, 0.5, 0.25, true),
                metric(2, 1, 0.4, 0.25, true), metric(2, 1, 0.5, 0.3, true));
        for (String unsafe : wrong) {
            saveComparison("[\"c1\",\"c2\"]", 4, unsafe, correct);
            assertWithheld();
        }
        saveComparison("[\"c1\",\"c2\"]", 5, metric(2, 1, 0.5, 0.25, true), correct);         // another number of runs
        assertWithheld();
        saveComparison("[\"c1\",\"c2\",\"zz\"]", 4, metric(2, 1, 0.5, 0.25, true), correct);  // a case nobody ran
        assertWithheld();
    }

    private void assertWithheld() {
        EvaluationComparison c = compare();
        assertThat(c.noiseTest().status()).isEqualTo("MISMATCH");
        assertThat(c.noiseTest().noiseRuns()).isEmpty();
        assertThat(c.cases().shared()).containsExactly("c1", "c2");
        assertThat(c.arms().get(0).metrics()).allSatisfy(m -> assertThat(m.verdict()).isNull());
    }

    @Test
    void anUnusableSavedFileCountsAsNotTested() throws IOException {
        Path dir = Files.createDirectories(results.resolve("comparisons"));
        Path file = dir.resolve(BASE + "_" + RUN + ".json");
        for (String content : List.of("{ not json", "{\"schema\":2,\"base\":\"" + BASE + "\",\"run\":\"" + RUN + "\"}",
                "{\"schema\":1,\"base\":\"" + RUN + "\",\"run\":\"" + RUN + "\"}",
                "{\"schema\":1,\"base\":\"" + BASE + "\",\"run\":\"" + BASE + "\"}")) {
            Files.writeString(file, content);
            assertThat(compare().noiseTest().status()).as(content).isEqualTo("NOT_TESTED");
        }
    }

    @Test
    void theSavedTestOfTheOppositeDirectionIsNotUsed() throws IOException {
        saveComparison("[\"c1\",\"c2\"]", 4, metric(2, 1, 0.5, 0.25, true), metric(2, 3, 0.5, 0.75, true));
        assertThat(service(results).compare(RUN, BASE).noiseTest().status()).isEqualTo("NOT_TESTED");
    }

    // ---- which runs ----

    @Test
    void badIdsUnknownRunsAndTheSameRunTwiceAreRefused() {
        EvaluationComparisonService service = service(results);
        assertThatThrownBy(() -> service.compare("../secret", RUN)).isInstanceOf(MealException.class);
        assertThatThrownBy(() -> service.compare(BASE, "a/b")).isInstanceOf(MealException.class);
        assertThatThrownBy(() -> service.compare(BASE, BASE)).isInstanceOf(MealException.class);
        assertThatThrownBy(() -> service.compare(BASE, "20200101-000000")).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.compare("comparisons", RUN)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void dataIsSyntheticOnlyWhenBothRunsSaySo() throws IOException {
        assertThat(compare().dataKind()).isEqualTo("synthetic");
        writeRun(BASE, "collected somewhere", row("c1", 0, true));
        assertThat(compare().dataKind()).isEqualTo("unknown");
        assertThat(service(results).compare(RUN, BASE).dataKind()).isEqualTo("unknown");
    }

    // ---- latency ----

    @Test
    void readsCompleteLatencyMeasurementsNewestFirst() throws IOException {
        String arm = "{\"runs\":3,\"counted\":2,\"left_out_waited\":1,\"left_out_error\":0,\"p50_ms\":10,\"p50_ci95_ms\":[8,12],"
                + "\"p95_ms\":20,\"p95_ci95_ms\":[18,22],\"max_ms\":21,\"over_30s\":0}";
        writeLatency("latency-20260101-000000", arm);
        writeLatency("latency-20260103-000000", "{\"runs\":3,\"counted\":0,\"left_out_waited\":3,\"left_out_error\":0}");
        writeLatency("latency-20260104-000000", arm);
        Files.writeString(results.resolve("latency-20260104-000000").resolve("INCOMPLETE.txt"), "do not quote");
        writeLatency("latency-latest", arm);
        Files.createDirectories(results.resolve("latency-20260105-000000"));

        List<LatencyMeasurement> list = service(results).listLatency();

        assertThat(list).extracting(LatencyMeasurement::id)
                .containsExactly("latency-20260103-000000", "latency-20260101-000000");
        assertThat(list.get(0).arms().get(0).p50Ms()).isNull();          // every run waited, so there is no number
        assertThat(list.get(0).arms().get(0).over30s()).isNull();
        assertThat(list.get(1).measuredAt()).isEqualTo("2026-01-01T00:00:00Z");
        assertThat(list.get(1).agentPrompt()).isEqualTo("v6");
        assertThat(list.get(1).arms().get(0)).isEqualTo(new LatencyMeasurement.ArmLatency("C", 3, 2, 1, 0, 10.0, 8.0,
                12.0, 20.0, 18.0, 22.0, 21.0, 0));
        assertThat(service(results.resolve("missing")).listLatency()).isEmpty();
    }

    private void writeLatency(String name, String arm) throws IOException {
        Files.writeString(Files.createDirectories(results.resolve(name)).resolve("summary.json"),
                "{\"meta\":{\"model\":\"m\",\"agent_prompt\":\"v6\",\"data\":\"synthetic\"},\"summary\":{\"arms\":{\"C\":" + arm + "}}}");
    }

    // ---- the real files in the repository ----

    @ParameterizedTest
    @CsvSource({"20261221-155952,20261221-215108", "20261221-215108,20261221-234509", "20261221-155952,20261221-234509"})
    void theRealComparisonsShowExactlyTheNumbersPythonSaved(String base, String run) throws IOException {
        Path real = Path.of("..", "evaluation", "results");
        Path file = real.resolve("comparisons").resolve(base + "_" + run + ".json");
        assumeTrue(Files.isRegularFile(file), "the real comparisons are not in this checkout");
        JsonNode saved = new ObjectMapper().readTree(file.toFile());

        EvaluationComparison c = service(real).compare(base, run);

        assertThat(c.noiseTest().status()).isEqualTo("TESTED");
        assertThat(c.cases().shared()).hasSize(34);
        assertThat(c.arms()).extracting(ArmComparison::id).containsExactly("A", "B", "C");
        for (ArmComparison arm : c.arms()) {
            JsonNode expected = saved.path("arms").path(arm.id());
            assertThat(arm.metrics()).extracting(MetricComparison::key).isEqualTo(EvaluationComparisonService.METRICS);
            for (MetricComparison m : arm.metrics()) {
                JsonNode e = expected.path("metrics").path(m.key());
                assertThat(m.baseCount()).isEqualTo(e.path("count").path("base").asInt());
                assertThat(m.runCount()).isEqualTo(e.path("count").path("run").asInt());
                assertThat(m.baseRate()).isEqualTo(e.path("rate").path("base").asDouble(), within(1e-9));
                assertThat(m.runRate()).isEqualTo(e.path("rate").path("run").asDouble(), within(1e-9));
                assertThat(m.difference()).isEqualTo(e.path("difference").asDouble(), within(1e-9));
                assertThat(!"NO_VISIBLE_DIFFERENCE".equals(m.verdict().outcome())).isEqualTo(e.path("visible").asBoolean());
            }
            for (String side : List.of("base", "run")) {
                var totals = "base".equals(side) ? arm.base() : arm.run();
                assertThat(totals.costUsdPerRun()).isEqualTo(expected.path("usd_per_run").path(side).asDouble(), within(1e-9));
                assertThat(totals.llmCallsPerRun()).isEqualTo(expected.path("calls_per_run").path(side).asDouble(), within(1e-9));
                assertThat(new ObjectMapper().<JsonNode>valueToTree(totals.statuses())).isEqualTo(expected.path("status").path(side));
            }
        }
    }
}
