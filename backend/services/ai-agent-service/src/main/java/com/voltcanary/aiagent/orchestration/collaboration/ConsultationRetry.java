package com.voltcanary.aiagent.orchestration.collaboration;

/** Whether a failed specialist call may be repeated. */
enum ConsultationRetry {
    NEVER,
    /** The provider may have done the work, so only its receipt can decide. */
    UNKNOWN_OUTCOME,
}
