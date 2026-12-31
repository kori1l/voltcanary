package com.voltcanary.alert.configurable.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;

/** Proof that a proposal was applied. The alert is absent when nothing had to be opened. */
public record WindowAlertReceipt(
    UUID proposalId,
    String proposalDigest,
    @JsonInclude(JsonInclude.Include.ALWAYS) UUID alertId,
    UUID receiptId
) {}
