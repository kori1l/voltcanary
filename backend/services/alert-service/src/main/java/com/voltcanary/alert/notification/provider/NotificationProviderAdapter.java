package com.voltcanary.alert.notification.provider;

import com.voltcanary.alert.notification.domain.NotificationChannelType;
import java.util.Map;

public interface NotificationProviderAdapter {
    NotificationChannelType channelType();

    default void validateConfig(Map<String, Object> config) {}

    NotificationDeliveryResult deliver(NotificationDeliveryCommand command);
}
