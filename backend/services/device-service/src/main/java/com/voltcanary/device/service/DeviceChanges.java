package com.voltcanary.device.service;

import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.web.OrganizationAudit.Action;
import com.voltcanary.common.web.OrganizationAudit.Snapshot;
import com.voltcanary.device.audit.AuditedAction;
import com.voltcanary.device.audit.DeviceAuditService;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.event.DeviceRegistryEventPublisher;
import com.voltcanary.device.event.RegistryAction;
import com.voltcanary.device.event.RegistryResource;
import com.voltcanary.device.security.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Records a change of a device in the audit trail and announces it to other services. */
@Service
@RequiredArgsConstructor
public class DeviceChanges {

    private final DeviceAuditService audit;
    private final DeviceRegistryEventPublisher events;

    static Snapshot snapshot(Device device) {
        return new Snapshot(
            device.getLocationId(),
            device.getStatus() == DeviceStatus.ACTIVE,
            null,
            null,
            null
        );
    }

    void created(AuthenticatedUser user, Device saved) {
        trail(user, saved, Action.DEVICE_CREATED, null);
        announce(user, saved, AuditedAction.DEVICE_CREATED, RegistryAction.CREATED);
    }

    void updated(AuthenticatedUser user, Device saved, Snapshot previous) {
        trail(user, saved, Action.DEVICE_UPDATED, previous);
        announce(user, saved, AuditedAction.DEVICE_UPDATED, RegistryAction.UPDATED);
    }

    void trail(AuthenticatedUser user, Device saved, Action action, Snapshot previous) {
        audit.change(user, saved.getAccountId(), saved.getId(), action, previous, snapshot(saved));
    }

    void announce(
        AuthenticatedUser user,
        Device saved,
        AuditedAction audited,
        RegistryAction action
    ) {
        audit.record(user, saved.getAccountId(), audited, saved.getId());
        events.publish(
            RegistryResource.DEVICE,
            action,
            saved.getAccountId(),
            saved.getId(),
            saved.getId(),
            saved.getStatus().name()
        );
    }
}
