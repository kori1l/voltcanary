package com.voltcanary.alert.notification.dto;

import com.voltcanary.common.events.alert.NotificationChannelType;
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
