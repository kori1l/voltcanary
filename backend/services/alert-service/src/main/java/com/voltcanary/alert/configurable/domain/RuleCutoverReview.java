package com.voltcanary.alert.configurable.domain;

import com.voltcanary.vcl.VclRuleCutoverIntent;
import java.time.Instant;
import java.util.UUID;

/** Consent of the owner for one exact cutover. */
public record RuleCutoverReview(
    UUID id,
    UUID accountId,
    UUID actorId,
    long grantEpoch,
    VclRuleCutoverIntent intent,
    String reviewDigest,
    Instant expiresAt,
    Instant confirmedAt
) {}
