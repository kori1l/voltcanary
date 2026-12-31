package com.voltcanary.aiagent.port;

/** Progress of one traced stage. */
public enum TraceStatus {
    STARTED,
    OBSERVED,
    SUCCEEDED,
    FAILED,
    UNKNOWN,
}
