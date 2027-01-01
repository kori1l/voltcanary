package com.voltcanary.alert.notification.dto;

import com.voltcanary.alert.notification.domain.NotificationAttemptStatus;
import com.voltcanary.alert.notification.domain.NotificationChannelType;
import com.voltcanary.alert.notification.domain.NotificationEventType;
import java.time.Instant;
import java.util.UUID;

public record NotificationAttemptResponse(
    UUID id,
    UUID alertId,
    UUID channelId,
    UUID accountId,
    NotificationChannelType channelType,
    NotificationEventType deliveryEventType,
    NotificationAttemptStatus status,
    int retryCount,
    int maxAttempts,
    Instant nextAttemptAt,
    boolean retryExhausted,
    String lastErrorCode,
    String providerResponseSummary,
    String providerMessageId,
    Instant createdAt,
    Instant updatedAt,
    Instant sentAt
) {}
