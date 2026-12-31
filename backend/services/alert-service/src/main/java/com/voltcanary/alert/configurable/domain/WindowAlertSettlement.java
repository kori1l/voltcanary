package com.voltcanary.alert.configurable.domain;

import java.util.UUID;

/** Final answer about a proposal whose worker does not know the result. */
public record WindowAlertSettlement(
    UUID proposalId,
    String proposalDigest,
    UUID alertId,
    UUID receiptId,
    Outcome outcome
) {
    public enum Outcome {
        RECORDED,
        GRANT_CLOSED,
    }
}
