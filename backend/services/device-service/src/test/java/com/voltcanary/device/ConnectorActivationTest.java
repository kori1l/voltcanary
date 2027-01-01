package com.voltcanary.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.events.device.DataSourceProtocol;
import com.voltcanary.common.events.device.DataSourceType;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.device.audit.DeviceAuditService;
import com.voltcanary.device.domain.DataSource;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.dto.DataSourceRequest;
import com.voltcanary.device.event.DeviceRegistryEventPublisher;
import com.voltcanary.device.event.SourceRuntimeConfigEventPublisher;
import com.voltcanary.device.repository.AccountRepository;
import com.voltcanary.device.repository.DataSourceRepository;
import com.voltcanary.device.repository.DeviceRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.security.DeviceActorRole;
import com.voltcanary.device.service.DataSourceService;
import com.voltcanary.device.service.OwnedDevices;
import com.voltcanary.device.service.SourceChanges;
import com.voltcanary.device.service.SourceConnections;
import com.voltcanary.device.telemetry.SourceRuntimeMappings;
import com.voltcanary.device.variable.application.VariableRetentionGuard;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class ConnectorActivationTest {

    private final OwnedDevices devices = mock(OwnedDevices.class);
    private final DataSourceRepository sources = mock(DataSourceRepository.class);
    private final SourceRuntimeMappings mappings = new SourceRuntimeMappings(
        new ObjectMapper(),
        mock(VariableRetentionGuard.class)
    );
    private final DataSourceService service = new DataSourceService(
        devices,
        mock(DeviceRepository.class),
        sources,
        new SourceConnections(mock(AccountRepository.class), sources, mappings),
        new SourceChanges(
            mock(DeviceAuditService.class),
            mock(DeviceRegistryEventPublisher.class),
            mock(SourceRuntimeConfigEventPublisher.class)
        ),
        mappings,
        Clock.systemUTC()
    );
    private final AuthenticatedUser owner = new AuthenticatedUser(
        UUID.randomUUID(),
        "owner@example.invalid",
        DeviceActorRole.USER
    );
    private final Device device = new Device();
    private final AtomicReference<DataSource> saved = new AtomicReference<>();

    ConnectorActivationTest() {
        device.setId(UUID.randomUUID());
        device.setAccountId(UUID.randomUUID());
        device.setStatus(DeviceStatus.ACTIVE);
        when(devices.lock(owner, device.getId())).thenReturn(device);
        when(sources.save(any(DataSource.class))).thenAnswer(call -> {
            DataSource source = call.getArgument(0);
            saved.set(source);
            when(sources.findByIdAndDeviceId(source.getId(), device.getId())).thenReturn(
                Optional.of(source)
            );
            return source;
        });
    }

    private DataSourceRequest request(
        DataSourceProtocol protocol,
        Map<String, Object> config,
        Map<String, Object> mapping,
        Map<String, String> refs
    ) {
        return new DataSourceRequest(
            DataSourceType.CUSTOM,
            protocol,
            "meter",
            mapping,
            config,
            refs,
            null
        );
    }

    @Test
    void stagesEndpointCompletesAndPreservesOwnerDisable() {
        var draft = request(
            DataSourceProtocol.MODBUS_TCP,
            Map.of("host", "meter"),
            Map.of(),
            Map.of()
        );
        var configured = request(
            DataSourceProtocol.MODBUS_TCP,
            Map.of("host", "meter", "pollingInterval", "2s"),
            Map.of("registers", List.of(Map.of("address", 0, "metric", "power"))),
            Map.of()
        );
        var id = service.create(owner, device.getId(), draft).id();
        assertThat(saved.get().getStatus()).isEqualTo(SourceStatus.DISABLED);
        service.update(owner, device.getId(), id, configured);
        assertThat(saved.get().getStatus()).isEqualTo(SourceStatus.ACTIVE);
        var revision = saved.get().runtimeConfigVersion();
        assertThatThrownBy(() -> service.update(owner, device.getId(), id, draft)).isInstanceOf(
            ApplicationFailure.class
        );
        assertThat(saved.get().runtimeConfigVersion()).isEqualTo(revision);
        service.disable(owner, device.getId(), id);
        service.update(owner, device.getId(), id, configured);
        assertThat(saved.get().getStatus()).isEqualTo(SourceStatus.DISABLED);
        assertThat(saved.get().isEnabled()).isFalse();
    }

    @Test
    void completesHttpDraftWithOnlyAGrantReferenceAndMetricPath() {
        var draft = request(
            DataSourceProtocol.HTTP_POLLING,
            Map.of("url", "https://meter/read"),
            Map.of(),
            Map.of()
        );
        var id = service.create(owner, device.getId(), draft).id();
        var configured = request(
            DataSourceProtocol.HTTP_POLLING,
            Map.of(
                "url",
                "https://meter/read",
                "pollInterval",
                "5s",
                "credentialHeaders",
                Map.of("Authorization", "sensor")
            ),
            Map.of("metrics", Map.of("temperature", "data.temp")),
            Map.of("sensor", "credential:meter")
        );
        long revision = saved.get().runtimeConfigVersion();
        var response = service.update(owner, device.getId(), id, configured, revision);
        assertThatThrownBy(() ->
            service.update(owner, device.getId(), id, configured, revision)
        ).isInstanceOfSatisfying(ApplicationFailure.class, failure ->
            assertThat(failure.code()).isEqualTo(DeviceFailure.STALE_CONNECTOR_PROFILE)
        );
        verify(sources, times(2)).save(any(DataSource.class));
        assertThat(response.id()).isEqualTo(id);
        assertThat(response.status()).isEqualTo(SourceStatus.ACTIVE);
        assertThat(response.credentialReferences()).isEqualTo(configured.credentialReferences());
        assertThat(response.mapping()).isEqualTo(configured.mapping());
    }

    @Test
    void repeatedRequestKeyReturnsTheSourceItAlreadyCreated() {
        var request = request(
            DataSourceProtocol.HTTP_POLLING,
            Map.of("url", "http://meter/read"),
            Map.of(),
            Map.of()
        );
        var first = service.create(owner, device.getId(), request, "row-1");
        assertThat(first.status()).isEqualTo(SourceStatus.DISABLED);
        when(sources.findById(first.id())).thenReturn(Optional.of(saved.get()));
        assertThat(service.create(owner, device.getId(), request, "row-1").id()).isEqualTo(
            first.id()
        );
        verify(sources, times(1)).save(any(DataSource.class));

        var changed = request(DataSourceProtocol.MQTT, Map.of(), Map.of(), Map.of());
        assertThatThrownBy(() ->
            service.create(owner, device.getId(), changed, "row-1")
        ).isInstanceOfSatisfying(ApplicationFailure.class, failure ->
            assertThat(failure.code()).isEqualTo(DeviceFailure.IDEMPOTENCY_KEY_REUSED)
        );
        assertThat(service.create(owner, device.getId(), request, "row-2").id()).isNotEqualTo(
            first.id()
        );
    }

    @Test
    void rejectsUnusableProfilesWithoutPersistingOrEchoingSecrets() {
        var power = Map.<String, Object>of(
            "nodes",
            List.of(Map.of("metric", "power", "nodeId", "ns=2;s=Power"))
        );
        var opc = Map.<String, Object>of(
            "endpointUrl",
            "opc.tcp://meter:4840",
            "securityPolicy",
            "Basic256Sha256"
        );
        for (var invalid : List.of(
            request(
                DataSourceProtocol.MQTT,
                Map.of("brokerUrl", "tcp://unknown"),
                Map.of(),
                Map.of()
            ),
            request(
                DataSourceProtocol.OPC_UA,
                Map.of("endpointReference", "meter"),
                Map.of(
                    "nodes",
                    List.of(
                        Map.of(
                            "metric",
                            "power",
                            "nodeId",
                            "ns=2;s=Power",
                            "dataType",
                            "UNSUPPORTED"
                        )
                    )
                ),
                Map.of()
            ),
            request(DataSourceProtocol.OPC_UA, opc, power, Map.of()),
            request(
                DataSourceProtocol.OPC_UA,
                Map.of("endpointReference", "meter", "securityMode", "Sign"),
                power,
                Map.of()
            ),
            request(
                DataSourceProtocol.HTTP_POLLING,
                Map.of(
                    "url",
                    "https://meter",
                    "pollingInterval",
                    "2s",
                    "credentialHeaders",
                    Map.of("Authorization", "login")
                ),
                Map.of(),
                Map.of()
            ),
            request(
                DataSourceProtocol.HTTP_POLLING,
                Map.of(
                    "url",
                    "https://meter",
                    "pollingInterval",
                    "2s",
                    "requestBody",
                    "fixture-secret"
                ),
                Map.of(),
                Map.of()
            ),
            request(
                DataSourceProtocol.MODBUS_TCP,
                Map.of("host", "meter", "pollingInterval", "1s"),
                Map.of(
                    "registers",
                    List.of(Map.of("address", 65535, "metric", "power", "dataType", "FLOAT32"))
                ),
                Map.of()
            ),
            request(
                DataSourceProtocol.MODBUS_TCP,
                Map.of("host", "meter"),
                Map.of(),
                Map.of("basicAuth", "fixture-secret")
            )
        )) {
            assertThatThrownBy(() -> service.create(owner, device.getId(), invalid))
                .isInstanceOfSatisfying(ApplicationFailure.class, failure ->
                    assertThat(failure.kind()).isEqualTo(FailureKind.INVALID_REQUEST)
                )
                .hasMessageNotContaining("fixture-secret");
            assertThat(saved.get()).isNull();
        }
    }
}
