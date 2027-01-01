package com.voltcanary.aiagent.port;

/** Progress of one traced stage. */
public enum TraceStatus {
    STARTED,
    OBSERVED,
    SUCCEEDED,
    FAILED,
    UNKNOWN,
    /** The turn stopped at a question to the user. */
    NEEDS_INPUT,
    RECEIVED,
    /** Budget taken before a model call and settled after it. */
    RESERVED,
    RECONCILED,
    /** The prepared outcome satisfied the assessment. */
    PASSED;

    /** Whether a stage with this status is finished, so losing the event would hide its outcome. */
    public boolean terminal() {
        return this == SUCCEEDED || this == FAILED || this == UNKNOWN;
    }
}
