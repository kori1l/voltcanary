package com.voltcanary.device.configurable.domain;

/** Owning data disposition selected by a reviewed schema migration. */
public enum NativeSchemaDataMode {
    PRESERVE,
    RESET,
    ARCHIVE,
}
