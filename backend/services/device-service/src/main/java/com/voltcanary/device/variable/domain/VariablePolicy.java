package com.voltcanary.device.variable.domain;

/** Definition admission, binding versions and bounded propagation policies. */
public final class VariablePolicy {

    public static final int MAX_VARIABLES_PER_TYPE = 100;
    public static final int MAX_REVISIONS = 1000;
    public static final int INITIAL_REVISION = 1;
    public static final int INITIAL_DEFINITION_VERSION = 1;
    public static final int UNBOUND_BINDING_VERSION = 0;
    public static final int MAX_ROLLOUT_TARGETS = 50;
    public static final int MAX_ROLLOUT_DIAGNOSTIC_CHARACTERS = 200;
    public static final int MAX_LISTED_ROLLOUTS = 500;
    public static final int DEFAULT_RECONCILE_BATCH = 50;
    public static final int UNAMBIGUOUS_SOURCE_COUNT = 1;
    public static final int MAX_ENABLED_SOURCE_BINDINGS = 32;
    public static final int MATCHED_ROW_COUNT = 1;
    public static final String BEFORE_FIRST_DEVICE_CURSOR = "";

    private VariablePolicy() {}
}
