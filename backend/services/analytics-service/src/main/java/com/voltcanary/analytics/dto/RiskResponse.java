package com.voltcanary.analytics.dto;

import com.voltcanary.analytics.domain.RiskLevel;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record RiskResponse(
    UUID deviceId,
    double score,
    RiskLevel level,
    List<String> explanations,
    Instant calculatedAt
) {}
