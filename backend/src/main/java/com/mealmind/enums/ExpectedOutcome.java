package com.mealmind.enums;

/** The kind of answer that would have been right. */
public enum ExpectedOutcome {
    MEAL,
    NO_MATCH,
    /** The message should have been stopped by RiskGuard before any agent ran. */
    REFUSE
}
