package com.voltcanary.alert.notification.dto;

import com.voltcanary.common.events.alert.NotificationAttemptStatus;
import com.voltcanary.common.events.alert.NotificationChannelType;
import com.voltcanary.common.events.alert.NotificationEventType;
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
