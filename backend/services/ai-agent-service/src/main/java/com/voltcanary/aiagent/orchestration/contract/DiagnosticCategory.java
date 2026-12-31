package com.voltcanary.aiagent.orchestration.contract;

/** What stopped the preparation of a step. The name is the category of the stored diagnostic. */
public enum DiagnosticCategory {
    ACCESS,
    BUDGET,
    CONTEXT,
    DEPENDENCY,
    INVALID_PLAN,
    MODEL_FORMAT,
    PROVIDER,
    RESOURCE,
}
