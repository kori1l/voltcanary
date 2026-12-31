package com.voltcanary.device.service;

import com.voltcanary.device.audit.AuditedAction;
import com.voltcanary.device.event.RegistryAction;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

/** A change that an owner makes to a source, as the audit log and as the event name it. */
@Getter
@Accessors(fluent = true)
@RequiredArgsConstructor
enum SourceChange {
    CREATED(AuditedAction.DATA_SOURCE_CREATED, RegistryAction.CREATED),
    UPDATED(AuditedAction.DATA_SOURCE_UPDATED, RegistryAction.UPDATED),
    DISABLED(AuditedAction.DATA_SOURCE_DISABLED, RegistryAction.DISABLED),
    TOKEN_ROTATED(AuditedAction.DATA_SOURCE_TOKEN_ROTATED, RegistryAction.TOKEN_ROTATED),
    TOKEN_REVOKED(AuditedAction.DATA_SOURCE_TOKEN_REVOKED, RegistryAction.TOKEN_REVOKED);

    private final AuditedAction audited;
    private final RegistryAction announced;
}
