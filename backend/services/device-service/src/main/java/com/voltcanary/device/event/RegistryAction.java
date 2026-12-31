package com.voltcanary.device.event;

/** What happened to a registry resource. The names are part of the event contract. */
public enum RegistryAction {
    ACCOUNT_DELETED_DECOMMISSIONED,
    ACCOUNT_DELETED_REVOKED,
    CREATED,
    DELETED,
    DEVICE_DELETED_REVOKED,
    DISABLED,
    STATUS_CHANGED,
    TOKEN_REVOKED,
    TOKEN_ROTATED,
    UPDATED,
}
