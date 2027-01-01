package com.voltcanary.ingestion.adapter.modbus;

import com.voltcanary.common.business.source.ModbusByteOrder;
import com.voltcanary.common.business.source.ModbusDataType;
import com.voltcanary.common.business.source.ModbusRegisterFunction;
import com.voltcanary.common.business.source.ModbusTimestampPolicy;
import com.voltcanary.common.business.source.ModbusWordOrder;
import com.voltcanary.ingestion.adapter.api.SourceRuntimeConfig;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.boot.convert.DurationStyle;

record ModbusTcpAdapterConfig(
    String host,
    int port,
    int unitId,
    Duration timeout,
    Duration pollingInterval,
    ModbusTimestampPolicy timestampPolicy,
    List<ModbusRegisterMapping> registers
) {
    private static final int REGISTER_SPACE = 1 << Short.SIZE;
    private static final int DEFAULT_TCP_PORT = 502;
    private static final int MAX_TCP_PORT = 65535;
    private static final int DEFAULT_UNIT_ID = 1;
    private static final int MAX_UNIT_ID = 255;
    private static final Duration DEFAULT_POLL_TIMEOUT = Duration.ofSeconds(5);

    static ModbusTcpAdapterConfig from(SourceRuntimeConfig sourceRuntimeConfig) {
        sourceRuntimeConfig.profile().modbus().requireConfigured();
        if (!"v1".equalsIgnoreCase(sourceRuntimeConfig.adapterConfigSchemaVersion())) {
            throw new IllegalArgumentException(
                "Unsupported Modbus TCP adapter config schema version"
            );
        }
        Map<String, Object> adapterConfig = sourceRuntimeConfig.adapterConfig();
        String host = string(adapterConfig, "host", null);
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Modbus TCP host is required");
        }
        int port = integer(adapterConfig, "port", DEFAULT_TCP_PORT);
        if (port < 1 || port > MAX_TCP_PORT) {
            throw new IllegalArgumentException("Modbus TCP port must be between 1 and 65535");
        }
        int unitId = integer(adapterConfig, "unitId", DEFAULT_UNIT_ID);
        if (unitId < 0 || unitId > MAX_UNIT_ID) {
            throw new IllegalArgumentException("Modbus TCP unitId must be between 0 and 255");
        }
        Duration timeout = duration(adapterConfig, "timeout", DEFAULT_POLL_TIMEOUT);
        Duration pollingInterval = duration(adapterConfig, "pollingInterval", null);
        if (pollingInterval == null) {
            pollingInterval = duration(adapterConfig, "pollInterval", null);
        }
        if (pollingInterval == null || pollingInterval.isZero() || pollingInterval.isNegative()) {
            throw new IllegalArgumentException("Modbus TCP polling interval must be positive");
        }
        ModbusTimestampPolicy timestampPolicy = enumValue(
            ModbusTimestampPolicy.class,
            string(adapterConfig, "timestampPolicy", "POLL_TIME"),
            "timestampPolicy"
        );
        return new ModbusTcpAdapterConfig(
            host.trim(),
            port,
            unitId,
            timeout,
            pollingInterval,
            timestampPolicy,
            registers(sourceRuntimeConfig.mapping())
        );
    }

    List<ModbusReadRequest> readRequests() {
        return registers
            .stream()
            .map(mapping ->
                new ModbusReadRequest(
                    mapping.function(),
                    mapping.address(),
                    mapping.dataType().registerCount()
                )
            )
            .toList();
    }

    private static List<ModbusRegisterMapping> registers(Map<String, Object> mapping) {
        Object value = mapping.get("registers");
        if (!(value instanceof List<?> rawRegisters) || rawRegisters.isEmpty()) {
            throw new IllegalArgumentException(
                "Modbus TCP mapping registers must be a non-empty array"
            );
        }
        List<ModbusRegisterMapping> registers = new ArrayList<>();
        var metrics = new HashSet<String>();
        for (Object item : rawRegisters) {
            if (!(item instanceof Map<?, ?> raw)) {
                throw new IllegalArgumentException(
                    "Modbus TCP register mapping entries must be objects"
                );
            }
            var register = register(raw);
            if (!metrics.add(register.metric())) {
                throw new IllegalArgumentException("Duplicate Modbus TCP metric");
            }
            registers.add(register);
        }
        return List.copyOf(registers);
    }

    private static ModbusRegisterMapping register(Map<?, ?> raw) {
        String metric = requiredString(raw, "metric");
        int address = integer(raw, "address", -1);
        ModbusRegisterFunction function = enumValue(
            ModbusRegisterFunction.class,
            string(raw, "function", "HOLDING_REGISTER"),
            "function"
        );
        ModbusDataType dataType = enumValue(
            ModbusDataType.class,
            string(raw, "dataType", "UINT16"),
            "dataType"
        );
        if (address < 0 || address > REGISTER_SPACE - dataType.registerCount()) {
            throw new IllegalArgumentException(
                "Modbus TCP register address range exceeds device space"
            );
        }
        return new ModbusRegisterMapping(
            metric,
            function,
            address,
            dataType,
            decimal(raw, "scale", 1.0),
            decimal(raw, "offset", 0.0),
            string(raw, "unit", null),
            enumValue(ModbusByteOrder.class, string(raw, "byteOrder", "BIG_ENDIAN"), "byteOrder"),
            enumValue(ModbusWordOrder.class, string(raw, "wordOrder", "BIG_ENDIAN"), "wordOrder")
        );
    }

    private static String requiredString(Map<?, ?> config, String key) {
        String value = string(config, key, null);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Modbus TCP " + key + " is required");
        }
        return value.trim();
    }

    private static String string(Map<?, ?> config, String key, String fallback) {
        Object value = config.get(key);
        if (value == null) {
            return fallback;
        }
        if (!(value instanceof String text)) {
            throw new IllegalArgumentException("Modbus TCP " + key + " must be a string");
        }
        return text;
    }

    private static int integer(Map<?, ?> config, String key, int fallback) {
        Object value = config.get(key);
        if (value == null) {
            return fallback;
        }
        if (value instanceof Number number) {
            try {
                return new BigDecimal(number.toString()).intValueExact();
            } catch (ArithmeticException invalid) {
                throw new IllegalArgumentException(key, invalid);
            }
        }
        throw new IllegalArgumentException("Modbus TCP " + key + " must be a number");
    }

    private static double decimal(Map<?, ?> config, String key, double fallback) {
        Object value = config.get(key);
        if (value == null) {
            return fallback;
        }
        if (value instanceof Number number && Double.isFinite(number.doubleValue())) {
            return number.doubleValue();
        }
        throw new IllegalArgumentException("Modbus TCP " + key + " must be a number");
    }

    private static Duration duration(Map<String, Object> config, String key, Duration fallback) {
        Object value = config.get(key);
        if (value == null) {
            return fallback;
        }
        if (value instanceof Number number) {
            try {
                return Duration.ofMillis(new BigDecimal(number.toString()).longValueExact());
            } catch (ArithmeticException invalid) {
                throw new IllegalArgumentException(key, invalid);
            }
        }
        if (value instanceof String text && !text.isBlank()) {
            return DurationStyle.detectAndParse(text.trim());
        }
        throw new IllegalArgumentException("Modbus TCP " + key + " must be a duration");
    }

    private static <T extends Enum<T>> T enumValue(Class<T> type, String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Modbus TCP " + field + " must not be blank");
        }
        String normalized = value.trim().replace('-', '_').toUpperCase(Locale.ROOT);
        return Enum.valueOf(type, normalized);
    }
}
