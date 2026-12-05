package com.voltcanary.analytics.domain;

/** Why policy resolution did not select an enabled model. */
public enum MlPolicyFallbackReason {
    BASELINE_HEURISTIC_FALLBACK,
    POLICY_DISABLED,
    ACCOUNT_UNKNOWN,
}
