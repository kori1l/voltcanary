package com.voltcanary.device.configurable.domain;

/** Dataset operation availability; sharing grants and row mutation operations have separate vocabularies. */
public enum NativeDatasetAction {
    QUERY,
    INSERT,
    UPDATE,
    DELETE,
    MIGRATE,
    SHARE,
    DASHBOARD,
    IMPORT,
    HISTORY,
    TEMPORAL_QUERY,
}
