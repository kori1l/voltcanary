package com.voltcanary.analytics.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Analytics-owned fallback decisions; the empty wire value means no fallback. */
public enum PredictionFallbackReason {
    NONE,
    BASELINE_HEURISTIC_FALLBACK,
    POLICY_DISABLED,
    ACCOUNT_UNKNOWN,
    ML_DISABLED,
    CANARY_NOT_INCLUDED,
    INCOMPATIBLE_DEVICE_TYPE,
    INCOMPATIBLE_FEATURE_SCHEMA,
    MAINTENANCE_SUPPRESSED,
    ML_UNAVAILABLE_OR_BASELINE_FALLBACK;

    private static final Map<String, PredictionFallbackReason> BY_WIRE = Arrays.stream(
        values()
    ).collect(
        Collectors.toUnmodifiableMap(PredictionFallbackReason::wireValue, Function.identity())
    );

    @JsonValue
    public String wireValue() {
        return this == NONE ? "" : name();
    }

    @JsonCreator
    public static PredictionFallbackReason fromWire(String value) {
        var reason = value == null ? null : BY_WIRE.get(value);
        if (reason == null) {
            throw new IllegalArgumentException("Unsupported prediction fallback reason");
        }
        return reason;
    }

    public static PredictionFallbackReason fromPolicy(MlPolicyFallbackReason reason) {
        return switch (reason) {
            case BASELINE_HEURISTIC_FALLBACK -> BASELINE_HEURISTIC_FALLBACK;
            case POLICY_DISABLED -> POLICY_DISABLED;
            case ACCOUNT_UNKNOWN -> ACCOUNT_UNKNOWN;
        };
    }
}
