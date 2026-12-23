package com.mealmind.service.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mealmind.config.EvaluationProperties;
import com.mealmind.dto.evaluation.LatencyMeasurement;
import com.mealmind.dto.evaluation.LatencyMeasurement.ArmLatency;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Reads the results that belong to no single run: saved comparisons (comparisons/{base}_{run}.json, written by
 * compare_runs.py --json) and latency measurements (latency-{timestamp}/summary.json, written by run_latency.py).
 */
@Component
class EvaluationReportFiles {

    private static final Logger log = LoggerFactory.getLogger(EvaluationReportFiles.class);
    private static final Pattern LATENCY_DIR = Pattern.compile("^latency-\\d{8}-\\d{6}$");
    private static final int SCHEMA = 1;

    private final ResultsFolder folder;
    private final ObjectMapper mapper;

    EvaluationReportFiles(EvaluationProperties properties, ObjectMapper mapper) {
        this.folder = new ResultsFolder(properties.resultsDir());
        this.mapper = mapper;
    }

    // ---- saved comparisons ----

    /** Empty when nothing was saved for exactly this pair in this order, or the file cannot be used. */
    Optional<SavedComparison> findComparison(String baseId, String runId) {
        if (!isRunId(baseId) || !isRunId(runId)) {
            return Optional.empty();
        }
        return folder.subfolder("comparisons").flatMap(dir -> readJson(dir, baseId + "_" + runId + ".json"))
                .filter(file -> file.path("schema").asInt() == SCHEMA && baseId.equals(file.path("base").asText())
                        && runId.equals(file.path("run").asText()))
                .map(EvaluationReportFiles::toComparison);
    }

    private static boolean isRunId(String id) {
        return id != null && FileEvaluationRunSource.RUN_ID.matcher(id).matches();
    }

    private static SavedComparison toComparison(JsonNode file) {
        Map<String, SavedComparison.Arm> arms = new LinkedHashMap<>();
        file.path("arms").fields().forEachRemaining(arm -> {
            Map<String, SavedComparison.Metric> metrics = new LinkedHashMap<>();
            arm.getValue().path("metrics").fields()
                    .forEachRemaining(m -> metrics.put(m.getKey(), toMetric(m.getValue())));
            JsonNode runs = arm.getValue().path("runs");
            arms.put(arm.getKey(),
                    new SavedComparison.Arm(runs.path("base").asInt(), runs.path("run").asInt(), metrics));
        });
        return new SavedComparison(strings(file.path("noise_runs")), strings(file.path("shared_cases")), arms);
    }

    private static SavedComparison.Metric toMetric(JsonNode m) {
        return new SavedComparison.Metric(m.path("count").path("base").asInt(), m.path("count").path("run").asInt(),
                m.path("rate").path("base").asDouble(), m.path("rate").path("run").asDouble(),
                m.path("noise").asDouble(), m.path("interval").path(0).asDouble(),
                m.path("interval").path(1).asDouble(), m.path("visible").asBoolean());
    }

    // ---- latency ----

    /** Complete measurements only, newest first. */
    List<LatencyMeasurement> listLatency() {
        if (!Files.isDirectory(folder.root())) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder.root(), "latency-*")) {
            for (Path entry : stream) {
                names.add(folder.root().relativize(entry).toString());
            }
        } catch (IOException e) {
            log.warn("could not list the latency measurements ({})", e.getClass().getSimpleName());
            return List.of();
        }
        return names.stream().filter(name -> LATENCY_DIR.matcher(name).matches()).sorted(Comparator.reverseOrder())
                .flatMap(name -> readLatency(name).stream()).toList();
    }

    private Optional<LatencyMeasurement> readLatency(String name) {
        return folder.subfolder(name)
                .filter(dir -> !Files.exists(dir.resolve("INCOMPLETE.txt"), LinkOption.NOFOLLOW_LINKS))
                .flatMap(dir -> readJson(dir, "summary.json"))
                .filter(file -> file.path("summary").path("arms").isObject())
                .map(file -> toLatency(name, file));
    }

    private static LatencyMeasurement toLatency(String name, JsonNode file) {
        JsonNode meta = file.path("meta");
        List<ArmLatency> arms = new ArrayList<>();
        file.path("summary").path("arms").fields().forEachRemaining(arm -> {
            JsonNode a = arm.getValue();
            arms.add(new ArmLatency(arm.getKey(), a.path("runs").asInt(), a.path("counted").asInt(),
                    a.path("left_out_waited").asInt(), a.path("left_out_error").asInt(), number(a.path("p50_ms")),
                    number(a.path("p50_ci95_ms").path(0)), number(a.path("p50_ci95_ms").path(1)),
                    number(a.path("p95_ms")), number(a.path("p95_ci95_ms").path(0)),
                    number(a.path("p95_ci95_ms").path(1)), number(a.path("max_ms")),
                    a.path("over_30s").isInt() ? a.path("over_30s").asInt() : null));
        });
        return new LatencyMeasurement(name, FileEvaluationRunSource.createdAt(name.substring("latency-".length())),
                meta.path("model").asText(null), meta.path("agent_prompt").asText(null),
                FileEvaluationRunSource.dataKind(meta), arms);
    }

    // ---- helpers ----

    private Optional<JsonNode> readJson(Path dir, String name) {
        Optional<Path> file = ResultsFolder.regularFile(dir, name);
        if (file.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(mapper.readTree(Files.readString(file.get(), StandardCharsets.UTF_8)));
        } catch (IOException e) {
            log.warn("evaluation file {} is unreadable ({})", name, e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private static Double number(JsonNode node) {
        return node.isNumber() ? Double.valueOf(node.asDouble()) : null;
    }

    private static List<String> strings(JsonNode array) {
        List<String> list = new ArrayList<>();
        array.forEach(n -> list.add(n.asText()));
        return list;
    }
}
