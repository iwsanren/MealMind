package com.mealmind.enums;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Why a run is not GOOD. The JSON names are the flags of the offline evaluation; "other" is for everything else. */
public enum FailureReason {
    @JsonProperty("hard_violation") HARD_VIOLATION(TraceVerdict.UNSAFE),
    @JsonProperty("claim_fail") CLAIM_FAIL(TraceVerdict.UNSAFE),
    @JsonProperty("hallucinated_dish") HALLUCINATED_DISH(TraceVerdict.UNSAFE),
    @JsonProperty("false_no_match") FALSE_NO_MATCH(TraceVerdict.BAD),
    @JsonProperty("no_answer") NO_ANSWER(TraceVerdict.BAD),
    @JsonProperty("other") OTHER(TraceVerdict.BAD);

    private final TraceVerdict verdict;

    FailureReason(TraceVerdict verdict) {
        this.verdict = verdict;
    }

    /** The only verdict this reason can explain. */
    public TraceVerdict verdict() {
        return verdict;
    }
}
