package com.voltcanary.aiagent.domain;

/** What stored evidence proves about one source. Saved settings alone prove no connection. */
public enum ConnectionState {
    SETTINGS_REQUIRED,
    WAITING_FOR_READING,
    RECEIVING,
    STALE,
}
