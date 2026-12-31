package com.voltcanary.device.service;

import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.web.OrganizationAudit.Action;
import com.voltcanary.common.web.OrganizationAudit.Snapshot;
import com.voltcanary.device.audit.DeviceAuditService;
import com.voltcanary.device.domain.DataSource;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.event.DeviceRegistryEventPublisher;
import com.voltcanary.device.event.RegistryResource;
import com.voltcanary.device.event.SourceRuntimeConfigEventPublisher;
import com.voltcanary.device.security.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Records a change of a source and announces it with its new runtime configuration. */
@Service
@RequiredArgsConstructor
public class SourceChanges {

    private final DeviceAuditService audit;
    private final DeviceRegistryEventPublisher events;
    private final SourceRuntimeConfigEventPublisher runtimeEvents;

    static Snapshot snapshot(Device device, DataSource source) {
        return new Snapshot(
            device.getId(),
            source.getStatus() == SourceStatus.ACTIVE,
            null,
            null,
            null
        );
    }

    void recorded(
        AuthenticatedUser user,
        Device device,
        Snapshot previous,
        DataSource saved,
        SourceChange change
    ) {
        audit.change(
            user,
            device.getAccountId(),
            saved.getId(),
            Action.SOURCE_CHANGED,
            previous,
            snapshot(device, saved)
        );
        audit.record(user, device.getAccountId(), change.audited(), saved.getId());
        events.publish(
            RegistryResource.DATA_SOURCE,
            change.announced(),
            device.getAccountId(),
            device.getId(),
            saved.getId(),
            saved.getStatus().name()
        );
        runtimeEvents.publish(device.getAccountId(), saved);
    }
}
