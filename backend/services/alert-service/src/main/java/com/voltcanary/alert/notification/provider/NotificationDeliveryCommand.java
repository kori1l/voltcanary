package com.voltcanary.alert.notification.provider;

import com.voltcanary.alert.notification.port.AlertNotificationRequest;
import com.voltcanary.common.events.alert.NotificationChannelType;
import com.voltcanary.common.events.alert.NotificationEventType;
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
