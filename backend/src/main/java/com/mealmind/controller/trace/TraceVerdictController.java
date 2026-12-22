package com.mealmind.controller.trace;

import com.mealmind.dto.trace.TraceExport;
import com.mealmind.dto.trace.TraceVerdictRequest;
import com.mealmind.enums.SourceMode;
import com.mealmind.security.CurrentUserId;
import com.mealmind.service.trace.TraceExportService;
import com.mealmind.service.trace.TraceVerdictService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Labels a user's own agent runs and exports the labeled ones as evaluation cases (docs/trace-labels.md). */
@RestController
@RequestMapping("/api/v1/debug/traces")
public class TraceVerdictController {

    private final TraceVerdictService traceVerdictService;
    private final TraceExportService traceExportService;

    public TraceVerdictController(TraceVerdictService traceVerdictService, TraceExportService traceExportService) {
        this.traceVerdictService = traceVerdictService;
        this.traceExportService = traceExportService;
    }

    @PutMapping("/{traceId}/verdict")
    public void save(@CurrentUserId Long userId, @PathVariable String traceId,
                     @RequestBody TraceVerdictRequest request) {
        traceVerdictService.save(userId, traceId, request);
    }

    @GetMapping("/export")
    public TraceExport export(@CurrentUserId Long userId, @RequestParam SourceMode sourceMode) {
        return traceExportService.export(userId, sourceMode);
    }
}
