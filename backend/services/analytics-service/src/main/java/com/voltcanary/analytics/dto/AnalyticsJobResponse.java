package com.voltcanary.analytics.dto;

import com.voltcanary.analytics.domain.AnalyticsJobStatus;
import com.voltcanary.analytics.domain.AnalyticsJobType;
import java.time.Instant;
import java.util.UUID;

public record AnalyticsJobResponse(
    UUID id,
    UUID deviceId,
    AnalyticsJobType jobType,
    AnalyticsJobStatus status,
    Instant createdAt,
    Instant startedAt,
    Instant completedAt,
    String errorMessage
) {}
