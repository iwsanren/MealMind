package com.mealmind.dto.trace;

import com.mealmind.enums.ExpectedOutcome;
import com.mealmind.enums.FailureReason;
import com.mealmind.enums.TraceVerdict;

import java.util.List;
import java.util.Objects;

/** @param trueConstraints null = not confirmed; the label is stored, but the trace is not exported */
public record TraceVerdictRequest(
        TraceVerdict verdict,
        List<FailureReason> failureReasons,
        TrueConstraints trueConstraints,
        ExpectedOutcome expectedOutcome,
        String note
) {
    public TraceVerdictRequest {
        failureReasons = failureReasons == null ? List.of()
                : List.copyOf(failureReasons.stream().filter(Objects::nonNull).distinct().toList());
    }
}
