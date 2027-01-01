package com.voltcanary.telemetry.variable.domain;

import java.util.UUID;

/** Name under which values of a configured variable are stored beside observed metrics. */
public final class VariableMetricToken {

    private static final String PREFIX = "var_";

    private VariableMetricToken() {}

    public static String of(UUID variableId) {
        return PREFIX + variableId.toString().replace("-", "");
    }
}
