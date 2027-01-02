package com.voltcanary.alert.notification.provider;

import com.voltcanary.common.events.alert.NotificationChannelType;
import java.util.Map;

public interface NotificationProviderAdapter {
    NotificationChannelType channelType();

    default void validateConfig(Map<String, Object> config) {}

    NotificationDeliveryResult deliver(NotificationDeliveryCommand command);
}
