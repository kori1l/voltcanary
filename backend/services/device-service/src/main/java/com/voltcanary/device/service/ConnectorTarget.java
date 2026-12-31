package com.voltcanary.device.service;

import com.voltcanary.common.events.device.DataSourceProtocol;
import com.voltcanary.device.dto.SourceConnectionMatch.Kind;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/** Derives an identity from connector parameters without contacting the endpoint. */
record ConnectorTarget(DataSourceProtocol protocol, Kind kind, List<String> parts) {
    private static final String HOST_FIELD = "host";
    private static final String PORT_FIELD = "port";
    private static final String UNIT_FIELD = "unitId";
    private static final String PROVIDER_FIELD = "provider";
    private static final String HSL_PROVIDER = "HSL_HFP";
    private static final String TRANSPORT_MODE_FIELD = "transportMode";
    private static final String EXTERNAL_VEHICLE_FIELD = "externalVehicleId";
    private static final String HTTP_METHOD_FIELD = "method";
    private static final String HTTP_URL_FIELD = "url";
    private static final String HTTP_ENDPOINT_FIELD = "endpoint";
    private static final String OPC_ENDPOINT_FIELD = "endpointUrl";
    private static final int MODBUS_DEFAULT_PORT = 502;
    private static final int MODBUS_DEFAULT_UNIT = 1;
    private static final int MAX_PORT = 65535;
    private static final int MAX_MODBUS_UNIT = 255;
    private static final int HTTP_DEFAULT_PORT = 80;
    private static final int HTTPS_DEFAULT_PORT = 443;
    private static final int OPC_UA_DEFAULT_PORT = 4840;
    private static final int INVALID_NUMBER = -1;
    private static final Pattern IPV6_LITERAL = Pattern.compile("[0-9a-fA-F:.]+");
    private static final Pattern VEHICLE_KEY = Pattern.compile("[0-9]{4}-[0-9]{5}");

    static Optional<ConnectorTarget> from(DataSourceProtocol protocol, Map<String, Object> config) {
        if (config == null || config.isEmpty()) {
            return Optional.empty();
        }
        return switch (protocol) {
            case MODBUS_TCP -> modbus(config);
            case REST -> hsl(config);
            case HTTP_POLLING -> endpoint(protocol, httpUrl(config), httpMethod(config));
            case OPC_UA -> endpoint(protocol, text(config, OPC_ENDPOINT_FIELD), "");
            default -> Optional.empty();
        };
    }

    private static Optional<ConnectorTarget> modbus(Map<String, Object> config) {
        String host = host(text(config, HOST_FIELD));
        int port = integer(config, PORT_FIELD, MODBUS_DEFAULT_PORT);
        int unit = integer(config, UNIT_FIELD, MODBUS_DEFAULT_UNIT);
        if (host.isEmpty() || port < 1 || port > MAX_PORT || unit < 0 || unit > MAX_MODBUS_UNIT) {
            return Optional.empty();
        }
        return Optional.of(
            new ConnectorTarget(
                DataSourceProtocol.MODBUS_TCP,
                Kind.SAME_TARGET,
                List.of(host, Integer.toString(port), Integer.toString(unit))
            )
        );
    }

    private static Optional<ConnectorTarget> hsl(Map<String, Object> config) {
        if (!HSL_PROVIDER.equals(text(config, PROVIDER_FIELD))) {
            return Optional.empty();
        }
        var mode = HslMode.parse(text(config, TRANSPORT_MODE_FIELD));
        String key = text(config, EXTERNAL_VEHICLE_FIELD);
        if (!VEHICLE_KEY.matcher(key).matches()) {
            return Optional.empty();
        }
        return mode.map(value ->
            new ConnectorTarget(
                DataSourceProtocol.REST,
                Kind.SAME_TARGET,
                List.of(HSL_PROVIDER, value.name(), key)
            )
        );
    }

    private static Optional<ConnectorTarget> endpoint(
        DataSourceProtocol protocol,
        String raw,
        String method
    ) {
        try {
            URI uri = URI.create(raw);
            if (
                uri.getHost() == null ||
                uri.getRawUserInfo() != null ||
                uri.getRawFragment() != null
            ) {
                return Optional.empty();
            }
            String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
            int defaultPort = switch (scheme) {
                case "http" -> protocol == DataSourceProtocol.HTTP_POLLING
                    ? HTTP_DEFAULT_PORT
                    : INVALID_NUMBER;
                case "https" -> protocol == DataSourceProtocol.HTTP_POLLING
                    ? HTTPS_DEFAULT_PORT
                    : INVALID_NUMBER;
                case "opc.tcp" -> protocol == DataSourceProtocol.OPC_UA
                    ? OPC_UA_DEFAULT_PORT
                    : INVALID_NUMBER;
                default -> INVALID_NUMBER;
            };
            int port = uri.getPort() == INVALID_NUMBER ? defaultPort : uri.getPort();
            if (defaultPort < 0 || port < 1 || port > MAX_PORT) {
                return Optional.empty();
            }
            String path = uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
            String query = uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery();
            return Optional.of(
                new ConnectorTarget(
                    protocol,
                    Kind.SHARED_ENDPOINT,
                    List.of(
                        scheme,
                        host(uri.getHost()),
                        Integer.toString(port),
                        path,
                        query,
                        method
                    )
                )
            );
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }

    private static String httpUrl(Map<String, Object> config) {
        return text(
            config,
            config.get(HTTP_URL_FIELD) == null ? HTTP_ENDPOINT_FIELD : HTTP_URL_FIELD
        );
    }

    private static String httpMethod(Map<String, Object> config) {
        String method = text(config, HTTP_METHOD_FIELD);
        return method.isEmpty() ? "GET" : method.toUpperCase(Locale.ROOT);
    }

    private static int integer(Map<String, Object> config, String key, int fallback) {
        Object value = config.get(key);
        if (value == null) {
            return fallback;
        }
        if (value instanceof Number number && number.doubleValue() == number.intValue()) {
            return number.intValue();
        }
        return INVALID_NUMBER;
    }

    private static String text(Map<String, Object> config, String key) {
        return config.get(key) instanceof String value ? value.strip() : "";
    }

    private static String host(String input) {
        String value = input.toLowerCase(Locale.ROOT);
        if (value.startsWith("[") && value.endsWith("]")) {
            value = value.substring(1, value.length() - 1);
        }
        if (value.indexOf(':') >= 0 && IPV6_LITERAL.matcher(value).matches()) {
            try {
                return InetAddress.getByName(value).getHostAddress();
            } catch (UnknownHostException invalid) {
                return "";
            }
        }
        return value.endsWith(".") ? value.substring(0, value.length() - 1) : value;
    }

    private enum HslMode {
        BUS,
        TRAM;

        static Optional<HslMode> parse(String text) {
            return switch (text) {
                case "bus" -> Optional.of(BUS);
                case "tram" -> Optional.of(TRAM);
                default -> Optional.empty();
            };
        }
    }
}
