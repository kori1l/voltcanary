package com.voltcanary.alert.notification.dto;

import com.voltcanary.alert.notification.domain.NotificationChannelType;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record NotificationChannelResponse(
    UUID id,
    UUID accountId,
    String name,
    NotificationChannelType channelType,
    Map<String, Object> config,
    String credentialsRef,
    boolean enabled,
    Instant createdAt,
    Instant updatedAt
) {}
