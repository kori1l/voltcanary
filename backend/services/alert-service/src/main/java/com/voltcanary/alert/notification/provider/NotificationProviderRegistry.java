package com.voltcanary.alert.notification.provider;

import com.voltcanary.alert.notification.domain.NotificationChannelType;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class NotificationProviderRegistry {

    private final Map<NotificationChannelType, NotificationProviderAdapter> adapters;

    public NotificationProviderRegistry(List<NotificationProviderAdapter> adapters) {
        this.adapters = adapters
            .stream()
            .collect(
                Collectors.toUnmodifiableMap(
                    NotificationProviderAdapter::channelType,
                    Function.identity()
                )
            );
    }

    public Optional<NotificationProviderAdapter> find(NotificationChannelType channelType) {
        return channelType == null
            ? Optional.empty()
            : Optional.ofNullable(adapters.get(channelType));
    }

    public boolean hasAdapter(NotificationChannelType channelType) {
        return find(channelType).isPresent();
    }
}
