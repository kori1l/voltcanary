package com.voltcanary.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.device.audit.DeviceAuditService;
import com.voltcanary.device.domain.DataSource;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.event.DeviceRegistryEventPublisher;
import com.voltcanary.device.event.SourceRuntimeConfigEventPublisher;
import com.voltcanary.device.repository.DataSourceRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.security.DeviceActorRole;
import com.voltcanary.device.service.OwnedDevices;
import com.voltcanary.device.service.SourceChanges;
import com.voltcanary.device.service.SourceCredentials;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DataSourceCredentialLifecycleTest {

    private final OwnedDevices devices = mock(OwnedDevices.class);
    private final DataSourceRepository sources = mock(DataSourceRepository.class);
    private final SourceRuntimeConfigEventPublisher events = mock(
        SourceRuntimeConfigEventPublisher.class
    );
    private final SourceCredentials service = new SourceCredentials(
        devices,
        sources,
        new SourceChanges(
            mock(DeviceAuditService.class),
            mock(DeviceRegistryEventPublisher.class),
            events
        ),
        Clock.systemUTC()
    );
    private final AuthenticatedUser owner = new AuthenticatedUser(
        UUID.randomUUID(),
        "qa@example.invalid",
        DeviceActorRole.USER
    );
    private final Device device = new Device();
    private final DataSource source = new DataSource();

    DataSourceCredentialLifecycleTest() {
        device.setId(UUID.randomUUID());
        device.setAccountId(UUID.randomUUID());
        device.setStatus(DeviceStatus.ACTIVE);
        source.setId(UUID.randomUUID());
        source.setDeviceId(device.getId());
        source.setEnabled(true);
        source.setStatus(SourceStatus.REVOKED);
        source.setTokenRevokedAt(Instant.now());
        source.setIngestionTokenHash("old-hash");
        when(devices.lock(owner, device.getId())).thenReturn(device);
        when(sources.findByIdAndDeviceId(source.getId(), device.getId())).thenReturn(
            Optional.of(source)
        );
        when(sources.save(any(DataSource.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void replacementTokenRestoresOnlyCredentialRevocationAndPublishesNewState() {
        var replacement = service.rotateToken(owner, device.getId(), source.getId());
        assertThat(source.getStatus()).isEqualTo(SourceStatus.ACTIVE);
        assertThat(source.getTokenRevokedAt()).isNull();
        assertThat(source.getIngestionTokenHash())
            .isNotEqualTo("old-hash")
            .doesNotContain(replacement.token());
        assertThat(source.getTokenPrefix()).isEqualTo(replacement.tokenPrefix());
        assertThat(source.runtimeConfigVersion()).isPositive();
        verify(events).publish(device.getAccountId(), source);
    }

    @Test
    void replacementDoesNotEnableIndependentlyDisabledSource() {
        source.setStatus(SourceStatus.DISABLED);
        source.setEnabled(false);
        service.rotateToken(owner, device.getId(), source.getId());
        assertThat(source.getStatus()).isEqualTo(SourceStatus.DISABLED);
        assertThat(source.isEnabled()).isFalse();
    }

    @Test
    void disabledAndDecommissionedDevicesCannotIssueCredentials() {
        for (var status : new DeviceStatus[] {
            DeviceStatus.DISABLED,
            DeviceStatus.DECOMMISSIONED,
        }) {
            device.setStatus(status);
            assertThatThrownBy(() ->
                service.rotateToken(owner, device.getId(), source.getId())
            ).isInstanceOfSatisfying(ApplicationFailure.class, failure ->
                assertThat(failure.kind()).isEqualTo(FailureKind.CONFLICT)
            );
        }
        assertThat(source.getIngestionTokenHash()).isEqualTo("old-hash");
        assertThat(source.getStatus()).isEqualTo(SourceStatus.REVOKED);
        verify(sources, never()).save(any());
        verify(events, never()).publish(any(), any());
    }
}
