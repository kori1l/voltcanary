package com.voltcanary.alert.notification.provider;

import com.voltcanary.alert.notification.domain.NotificationChannelType;
import com.voltcanary.alert.notification.domain.NotificationEventType;
import com.voltcanary.alert.notification.port.AlertNotificationRequest;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record NotificationDeliveryCommand(
    UUID attemptId,
    UUID channelId,
    NotificationChannelType channelType,
    String idempotencyKey,
    NotificationEventType deliveryEventType,
    Map<String, Object> channelConfig,
    String credentialsRef,
    AlertNotificationRequest alert,
    Instant sentAt
) {}
