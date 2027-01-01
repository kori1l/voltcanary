package com.voltcanary.alert.notification.dto;

import com.voltcanary.alert.notification.domain.NotificationAttemptStatus;
import com.voltcanary.alert.notification.domain.NotificationChannelType;
import java.time.Instant;
import java.util.UUID;

public record NotificationChannelDiagnosticsResponse(
    UUID channelId,
    UUID accountId,
    NotificationChannelType channelType,
    boolean enabled,
    boolean adapterRegistered,
    Instant lastSuccessfulDeliveryAt,
    Instant lastFailureAt,
    String lastFailureErrorCode,
    String lastFailureSummary,
    long retryingCount,
    long failedCount,
    long pendingCount,
    Long oldestPendingOrRetryingAgeSeconds,
    UUID lastTestAttemptId,
    NotificationAttemptStatus lastTestAttemptStatus,
    int lastTestRetryCount,
    int lastTestMaxAttempts,
    Instant lastTestNextAttemptAt,
    boolean lastTestRetryExhausted
) {}
