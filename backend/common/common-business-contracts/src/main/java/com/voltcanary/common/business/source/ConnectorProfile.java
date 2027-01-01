package com.voltcanary.common.business.source;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/** Pure source validation. Network access and resolution of grants belong to ingestion. */
public record ConnectorProfile(
    Map<String, Object> config,
    Map<String, Object> mapping,
    Map<String, String> references,
    Function<String, Duration> parseDuration
) {
    public enum Method {
        GET,
        POST,
    }

    public enum OpcValue {
        AUTO,
        BOOLEAN,
        STRING,
        FLOAT,
        DOUBLE,
        INT16,
        INT32,
        INT64,
        UINT16,
        UINT32,
        UINT64,
    }

    public enum Readiness {
        ENDPOINT_ONLY,
        CONFIGURED;

        public void requireConfigured() {
            if (this != CONFIGURED) {
                throw new IllegalArgumentException("Incomplete connector profile");
            }
        }
    }

    private enum Policy {
        None,
        Basic256Sha256,
    }

    private enum Mode {
        None,
        Sign,
        SignAndEncrypt,
    }

    private static final int REGISTER_COUNT = 1 << Short.SIZE;
    private static final int MAX_PORT = 65535;
    private static final int MAX_UNIT = 255;
    private static final int MAX_QUEUE = 10_000;
    private static final int MAX_REQUEST_BYTES = 64 * 1024;
    private static final int MAX_HEADERS = 32;
    private static final Duration MAX_INTERVAL = Duration.ofMillis(Integer.toUnsignedLong(-1));
    private static final Duration MIN_INTERVAL = Duration.ofMillis(1);
    private static final Set<String> HTTP_SETTINGS = Set.of(
        "url",
        "endpoint",
        "method",
        "pollInterval",
        "pollingInterval",
        "timeout",
        "headers",
        "credentialHeaders",
        "requestBody"
    );
    private static final Set<String> MODBUS_SETTINGS = Set.of(
        "host",
        "port",
        "unitId",
        "pollInterval",
        "pollingInterval",
        "timeout",
        "timestampPolicy"
    );
    private static final Set<String> OPC_SETTINGS = Set.of(
        "endpointUrl",
        "endpoint",
        "endpointReference",
        "securityPolicy",
        "securityMode",
        "authenticationMode",
        "sessionTimeout",
        "publishingInterval",
        "samplingInterval",
        "queueSize",
        "timestampPolicy",
        "pollInterval",
        "pollingInterval"
    );
    private static final Set<String> REGISTER_FIELDS = Set.of(
        "address",
        "metric",
        "function",
        "dataType",
        "byteOrder",
        "wordOrder",
        "scale",
        "offset",
        "unit"
    );
    private static final Set<String> NODE_FIELDS = Set.of(
        "nodeId",
        "metric",
        "browsePath",
        "namespaceUri",
        "dataType",
        "scale",
        "offset",
        "unit"
    );

    public ConnectorProfile {
        config = config == null ? Map.of() : config;
        mapping = mapping == null ? Map.of() : mapping;
        references = references == null ? Map.of() : references;
    }

    public Readiness mqtt() {
        if (!config.isEmpty() || !references.isEmpty()) {
            invalid("MQTT deployment settings");
        }
        return Readiness.CONFIGURED;
    }

    public Readiness modbus() {
        settings(MODBUS_SETTINGS);
        if (!references.isEmpty()) {
            invalid("credentialReferences");
        }
        var host = required(config, "host");
        if (
            host.matches(".*[\\s/@?#].*") ||
            URI.create(
                "tcp://" + (host.contains(":") && !host.startsWith("[") ? "[" + host + "]" : host)
            ).getHost() == null
        ) {
            invalid("host");
        }
        integer(config, "port", 1, MAX_PORT);
        integer(config, "unitId", 0, MAX_UNIT);
        option(config, "timestampPolicy", ModbusTimestampPolicy.POLL_TIME);
        if (endpointOnly(Set.of("host", "port", "unitId"))) {
            return Readiness.ENDPOINT_ONLY;
        }
        requireInterval();
        for (var row : rows("registers")) {
            if (!REGISTER_FIELDS.containsAll(row.keySet())) {
                invalid("registers");
            }
            var type = option(row, "dataType", ModbusDataType.UINT16);
            if (!row.containsKey("address")) {
                invalid("address");
            }
            integer(row, "address", 0, REGISTER_COUNT - type.registerCount());
            option(row, "function", ModbusRegisterFunction.HOLDING_REGISTER);
            option(row, "byteOrder", ModbusByteOrder.BIG_ENDIAN);
            option(row, "wordOrder", ModbusWordOrder.BIG_ENDIAN);
        }
        return Readiness.CONFIGURED;
    }

    public Readiness http() {
        settings(HTTP_SETTINGS);
        var endpoint = endpoint("url");
        if (
            !"http".equalsIgnoreCase(endpoint.getScheme()) &&
            !"https".equalsIgnoreCase(endpoint.getScheme())
        ) {
            invalid("HTTP polling endpoint must use http or https");
        }
        var method = option(config, "method", Method.GET);
        if (endpointOnly(Set.of("url", "endpoint", "method"))) {
            return Readiness.ENDPOINT_ONLY;
        }
        requireInterval();
        if (config.containsKey("requestBody")) {
            if (
                !(config.get("requestBody") instanceof String body) ||
                method != Method.POST ||
                body.getBytes(StandardCharsets.UTF_8).length > MAX_REQUEST_BYTES
            ) {
                invalid("requestBody");
            }
        }
        var names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        var used = new HashSet<String>();
        var request = HttpRequest.newBuilder(endpoint);
        for (var entry : object(config, "headers").entrySet()) {
            String name = text(entry.getKey(), "headers");
            if (
                name.matches("(?i).*(authorization|cookie|api.?key|token|secret).*") ||
                !names.add(name)
            ) {
                invalid("headers");
            }
            request.header(name, text(entry.getValue(), "headers"));
        }
        for (var entry : object(config, "credentialHeaders").entrySet()) {
            String name = text(entry.getKey(), "credentialHeaders");
            if (!names.add(name)) {
                invalid("credentialHeaders");
            }
            request.header(name, "reference");
            used.add(text(entry.getValue(), "credentialHeaders"));
        }
        if (names.size() > MAX_HEADERS) {
            invalid("headers");
        }
        requireReferences(used);
        if (mapping.containsKey("timestampPath")) {
            path(mapping.get("timestampPath"));
        }
        if (mapping.containsKey("metrics")) {
            var metrics = object(mapping, "metrics");
            if (metrics.isEmpty()) {
                invalid("metrics");
            }
            metrics.forEach((metric, value) -> {
                text(metric, "metric");
                path(value);
            });
        }
        return Readiness.CONFIGURED;
    }

    public Readiness opcUa() {
        settings(OPC_SETTINGS);
        if (config.containsKey("endpointReference")) {
            required(config, "endpointReference");
            if (config.containsKey("endpointUrl") || config.containsKey("endpoint")) {
                invalid("endpointReference");
            }
        } else if (!"opc.tcp".equalsIgnoreCase(endpoint("endpointUrl").getScheme())) {
            invalid("endpointUrl");
        }
        if (endpointOnly(Set.of("endpointUrl", "endpoint", "endpointReference"))) {
            return Readiness.ENDPOINT_ONLY;
        }
        var policy = config.containsKey("securityPolicy")
            ? Policy.valueOf(required(config, "securityPolicy"))
            : Policy.None;
        var mode = config.containsKey("securityMode")
            ? Mode.valueOf(required(config, "securityMode"))
            : policy == Policy.None
              ? Mode.None
              : Mode.SignAndEncrypt;
        var auth = option(config, "authenticationMode", OpcUaAuthenticationMode.ANONYMOUS);
        if (
            (policy == Policy.None) != (mode == Mode.None) ||
            (policy == Policy.None && auth != OpcUaAuthenticationMode.ANONYMOUS)
        ) {
            invalid("securityMode");
        }
        var refs = new HashSet<String>();
        if (policy != Policy.None) {
            refs.addAll(Set.of("trustList", "applicationCertificate", "applicationPrivateKey"));
        }
        switch (auth) {
            case USERNAME -> refs.addAll(Set.of("username", "password"));
            case CERTIFICATE -> refs.addAll(Set.of("clientCertificate", "privateKey"));
            case ANONYMOUS -> {
            }
        }
        requireReferences(refs);
        integer(config, "queueSize", 1, MAX_QUEUE);
        option(config, "timestampPolicy", OpcUaTimestampPolicy.SOURCE_TIME);
        for (var row : rows("nodes")) {
            if (!NODE_FIELDS.containsAll(row.keySet())) {
                invalid("nodes");
            }
            var type = option(row, "dataType", OpcValue.AUTO);
            if (
                (type == OpcValue.BOOLEAN || type == OpcValue.STRING) &&
                (row.containsKey("scale") || row.containsKey("offset"))
            ) {
                invalid("scale");
            }
            if (row.containsKey("nodeId") == row.containsKey("browsePath")) {
                invalid("nodeId or browsePath");
            }
            if (row.containsKey("nodeId")) {
                String id = required(row, "nodeId");
                if (!id.matches("(?:ns=\\d+;)?(?:i=\\d+|[gsb]=.+)")) {
                    invalid("nodeId");
                }
            } else {
                for (String part : required(row, "browsePath").split("/", -1)) {
                    if (part.isBlank()) {
                        invalid("browsePath");
                    }
                }
            }
            if (row.containsKey("namespaceUri")) {
                required(row, "namespaceUri");
            }
        }
        return Readiness.CONFIGURED;
    }

    private void settings(Set<String> allowed) {
        if (references.containsKey("ingestionToken")) {
            invalid("credentialReferences");
        }
        for (String reference : references.values()) {
            if (
                reference == null ||
                reference.isBlank() ||
                reference.chars().anyMatch(Character::isWhitespace) ||
                reference.contains("-----BEGIN")
            ) {
                invalid("credentialReferences");
            }
        }
        if (!allowed.containsAll(config.keySet())) {
            invalid("adapterConfig");
        }
        if (config.containsKey("pollInterval") && config.containsKey("pollingInterval")) {
            invalid("pollInterval");
        }
        for (var key : List.of(
            "pollInterval",
            "pollingInterval",
            "timeout",
            "sessionTimeout",
            "publishingInterval",
            "samplingInterval"
        )) {
            if (!config.containsKey(key)) {
                continue;
            }
            Object raw = config.get(key);
            try {
                var duration =
                    raw instanceof Number number
                        ? Duration.ofMillis(new BigDecimal(number.toString()).longValueExact())
                        : parseDuration.apply(text(raw, key));
                if (duration.compareTo(MIN_INTERVAL) < 0 || duration.compareTo(MAX_INTERVAL) > 0) {
                    invalid(key);
                }
            } catch (RuntimeException failure) {
                throw new IllegalArgumentException(key);
            }
        }
    }

    private boolean endpointOnly(Set<String> fields) {
        return fields.containsAll(config.keySet()) && mapping.isEmpty() && references.isEmpty();
    }

    private void requireReferences(Set<String> expected) {
        if (!expected.equals(references.keySet())) {
            invalid("credentialReferences");
        }
        expected.forEach(key -> required(references, key));
    }

    private void requireInterval() {
        if (!config.containsKey("pollInterval") && !config.containsKey("pollingInterval")) {
            invalid("pollingInterval");
        }
    }

    private URI endpoint(String field) {
        if (config.containsKey(field) && config.containsKey("endpoint")) {
            invalid(field);
        }
        var uri = URI.create(required(config, config.containsKey(field) ? field : "endpoint"));
        if (
            uri.getHost() == null ||
            uri.getUserInfo() != null ||
            uri.getFragment() != null ||
            uri.getPort() == 0 ||
            uri.getPort() > MAX_PORT
        ) {
            invalid(field);
        }
        return uri;
    }

    private List<Map<?, ?>> rows(String field) {
        if (!(mapping.get(field) instanceof List<?> rows) || rows.isEmpty()) {
            throw new IllegalArgumentException(field);
        }
        var names = new HashSet<String>();
        var result = new ArrayList<Map<?, ?>>();
        for (var element : rows) {
            if (!(element instanceof Map<?, ?> row)) {
                throw new IllegalArgumentException(field);
            }
            if (!names.add(required(row, "metric"))) {
                invalid("metric");
            }
            for (String key : List.of("scale", "offset")) {
                if (
                    row.containsKey(key) &&
                    (!(row.get(key) instanceof Number n) || !Double.isFinite(n.doubleValue()))
                ) {
                    invalid(key);
                }
            }
            if (row.containsKey("unit")) {
                required(row, "unit");
            }
            result.add(row);
        }
        return result;
    }

    private static void integer(Map<?, ?> input, String key, int min, int max) {
        if (!input.containsKey(key)) {
            return;
        }
        if (!(input.get(key) instanceof Number n)) {
            throw new IllegalArgumentException(key);
        }
        try {
            int value = new BigDecimal(n.toString()).intValueExact();
            if (value < min || value > max) {
                invalid(key);
            }
        } catch (ArithmeticException failure) {
            invalid(key);
        }
    }

    private static <T extends Enum<T>> T option(Map<?, ?> input, String key, T fallback) {
        return input.containsKey(key)
            ? Enum.valueOf(
                  fallback.getDeclaringClass(),
                  required(input, key).replace('-', '_').toUpperCase(Locale.ROOT)
              )
            : fallback;
    }

    private static Map<?, ?> object(Map<?, ?> input, String key) {
        if (!input.containsKey(key)) {
            return Map.of();
        }
        if (!(input.get(key) instanceof Map<?, ?> object)) {
            throw new IllegalArgumentException(key);
        }
        return object;
    }

    private static void path(Object value) {
        for (var part : text(value, "path").split("\\.", -1)) {
            if (part.isBlank()) {
                invalid("path");
            }
        }
    }

    private static String required(Map<?, ?> input, String key) {
        return text(input.get(key), key);
    }

    private static String text(Object value, String key) {
        if (!(value instanceof String text) || text.isBlank() || !text.equals(text.strip())) {
            throw new IllegalArgumentException(key);
        }
        return text;
    }

    private static void invalid(String key) {
        throw new IllegalArgumentException(key);
    }
}
