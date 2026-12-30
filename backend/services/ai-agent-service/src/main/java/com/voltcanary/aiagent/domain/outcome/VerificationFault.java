package com.voltcanary.aiagent.domain.outcome;

/** Safe fault codes shared with the recovery owner. */
public enum VerificationFault {
    OUTCOME_MISSING,
    UNEXPECTED_CHANGE,
    NO_EFFECT,
    LAYOUT_CONFLICT,
}
