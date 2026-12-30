package com.voltcanary.aiagent.domain.outcome;

/** Verdict on a whole compound candidate. There is no partial acceptance. */
public enum VerificationStatus {
    APPLIED,
    ALREADY_SATISFIED,
    REJECTED,
}
