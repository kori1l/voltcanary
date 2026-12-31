package com.voltcanary.device.service;

import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.events.device.DataSourceType;
import com.voltcanary.device.domain.DataSource;
import com.voltcanary.device.event.DeviceRegistryEventPublisher;
import com.voltcanary.device.event.RegistryAction;
import com.voltcanary.device.event.RegistryResource;
import com.voltcanary.device.event.SourceRuntimeConfigEventPublisher;
import com.voltcanary.device.repository.DataSourceRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Takes every credential away from the sources of a device that is being deleted. */
@Service
@RequiredArgsConstructor
public class RetiredDeviceSources {

    private final DataSourceRepository sources;
    private final DeviceRegistryEventPublisher events;
    private final SourceRuntimeConfigEventPublisher runtimeEvents;

    /** Locks the sources and tells whether no real source belongs to the device. */
    boolean lockSimulatorsOnly(UUID device) {
        return sources
            .lockForRuntimeByDeviceIds(List.of(device))
            .stream()
            .allMatch(source -> source.getSourceType() == DataSourceType.SIMULATOR);
    }

    /** @return the external IDs of the revoked sources */
    List<String> revokeAll(UUID account, UUID device, Instant now) {
        var bindings = sources.lockForRuntimeByDeviceIds(List.of(device));
        List<String> sourceIds = bindings.stream().map(DataSource::getSourceId).toList();
        for (var source : bindings) {
            source.setEnabled(false);
            source.setStatus(SourceStatus.REVOKED);
            source.setTokenRevokedAt(now);
            source.setIngestionTokenHash(null);
            source.setTokenPrefix(null);
            source.setCredentialsRef(null);
            source.setConnectionRef(null);
            source.setCredentialReferencesJson("{}");
            source.advanceRuntimeVersion(now);
            sources.save(source);
            runtimeEvents.publish(account, source);
            events.publish(
                RegistryResource.DATA_SOURCE,
                RegistryAction.DEVICE_DELETED_REVOKED,
                account,
                device,
                source.getId(),
                source.getStatus().name()
            );
        }
        return sourceIds;
    }
}
