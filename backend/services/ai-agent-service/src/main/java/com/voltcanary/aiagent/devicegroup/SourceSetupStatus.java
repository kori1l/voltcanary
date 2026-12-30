package com.voltcanary.aiagent.devicegroup;

/** What is known about a source right after setup. None of these states proves a reading. */
public enum SourceSetupStatus {
    SOURCE_NOT_CONNECTED,
    SOURCE_SETTINGS_REQUIRED,
    SOURCE_WAITING_FOR_READING,
    SOURCE_REJECTED,
}
