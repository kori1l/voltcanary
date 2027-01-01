package com.voltcanary.alert.configurable.domain;

import com.voltcanary.vcl.VclRulePauseIntent;
import java.time.Instant;
import java.util.UUID;

/** Consent of the owner for stopping one deployed rule. */
public record RulePauseReview(
    UUID id,
    UUID accountId,
    UUID actorId,
    VclRulePauseIntent intent,
    String reviewDigest,
    Instant expiresAt,
    Instant confirmedAt
) {}
