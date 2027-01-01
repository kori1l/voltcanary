package com.voltcanary.analytics.dto;

import com.voltcanary.analytics.domain.RecommendationPriority;
import java.time.Instant;
import java.util.UUID;

public record RecommendationResponse(
    UUID id,
    UUID deviceId,
    String title,
    String description,
    RecommendationPriority priority,
    Instant createdAt
) {}
