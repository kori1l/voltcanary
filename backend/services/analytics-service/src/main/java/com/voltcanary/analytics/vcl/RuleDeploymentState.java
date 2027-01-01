package com.voltcanary.analytics.vcl;

/** Lifecycle of one deployed rule epoch. */
public enum RuleDeploymentState {
    STAGED,
    ACTIVATING,
    ACTIVE,
    DRAINING,
    PAUSED,
    REVOKED,
}
