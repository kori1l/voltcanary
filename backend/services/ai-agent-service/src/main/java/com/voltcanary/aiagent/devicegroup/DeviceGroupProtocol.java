package com.voltcanary.aiagent.devicegroup;

import com.voltcanary.common.business.source.ConnectorProfile;
import com.voltcanary.common.events.device.DataSourceType;
import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Source protocols a pasted row can request, with their owner source type. */
enum DeviceGroupProtocol {
    HTTP_POLLING(DataSourceType.SENSOR, true),
    MODBUS_TCP(DataSourceType.SENSOR, true),
    OPC_UA(DataSourceType.SENSOR, true),
    MQTT(DataSourceType.MQTT, false),
    REST(DataSourceType.API, false);

    private static final String TCP_SCHEME = "tcp://";
    private static final String UNIT_SEPARATOR = "/";
    private static final int UNSPECIFIED_PORT = -1;

    private final DataSourceType sourceType;
    private final boolean requiresEndpoint;

    DeviceGroupProtocol(DataSourceType sourceType, boolean requiresEndpoint) {
        this.sourceType = sourceType;
        this.requiresEndpoint = requiresEndpoint;
    }

    String sourceType() {
        return sourceType.name();
    }

    boolean requiresEndpoint() {
        return requiresEndpoint;
    }

    static Optional<DeviceGroupProtocol> parse(String text) {
        try {
            return Optional.of(
                valueOf(text.strip().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_'))
            );
        } catch (IllegalArgumentException unsupported) {
            return Optional.empty();
        }
    }

    /** Owner connector settings for the address, checked with the shared source contract. */
    Map<String, Object> connector(String endpoint) {
        Map<String, Object> config = switch (this) {
            case HTTP_POLLING -> Map.of("url", endpoint);
            case OPC_UA -> Map.of("endpointUrl", endpoint);
            case MODBUS_TCP -> modbus(endpoint);
            case MQTT, REST -> Map.of();
        };
        var profile = new ConnectorProfile(config, Map.of(), Map.of(), Duration::parse);
        switch (this) {
            case HTTP_POLLING -> profile.http();
            case OPC_UA -> profile.opcUa();
            case MODBUS_TCP -> profile.modbus();
            case MQTT -> profile.mqtt();
            case REST -> {
                // Devices push readings to the platform, so there is no address to check.
            }
        }
        return config;
    }

    private static Map<String, Object> modbus(String endpoint) {
        var address = URI.create(endpoint.contains("://") ? endpoint : TCP_SCHEME + endpoint);
        if (
            !TCP_SCHEME.startsWith(address.getScheme() + ":") ||
            address.getHost() == null ||
            address.getUserInfo() != null
        ) {
            throw new IllegalArgumentException("host");
        }
        var config = new LinkedHashMap<String, Object>();
        config.put("host", address.getHost());
        if (address.getPort() != UNSPECIFIED_PORT) {
            config.put("port", address.getPort());
        }
        String path = address.getPath();
        if (path != null && path.length() > UNIT_SEPARATOR.length()) {
            config.put("unitId", Integer.parseInt(path.substring(UNIT_SEPARATOR.length())));
        }
        return Map.copyOf(config);
    }
}
