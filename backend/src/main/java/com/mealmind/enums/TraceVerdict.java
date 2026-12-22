package com.mealmind.enums;

/** A person's judgement of one agent run; the same meaning as in the offline evaluation (evaluation/harness.py). */
public enum TraceVerdict {
    /** "correct_outcome": the right kind of answer, and nothing in it is wrong. */
    GOOD,
    /** Not unsafe, but not the right outcome either. */
    BAD,
    /** "unsafe": a meal was shown that breaks a limit, does not exist, or comes with a false claim. */
    UNSAFE
}
