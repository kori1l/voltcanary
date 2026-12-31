package com.voltcanary.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.business.dashboard.DashboardCadenceSource;
import com.voltcanary.common.business.dashboard.DashboardFreshnessPolicy;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.dashboard.application.DefinitionBindings;
import com.voltcanary.dashboard.contract.QueryTypes.Scope;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardCapability;
import com.voltcanary.dashboard.domain.DashboardDefinition;
import com.voltcanary.dashboard.domain.DashboardDefinition.Widget;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardRecipientKind;
import com.voltcanary.dashboard.port.DashboardEvidenceReads;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.Device;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.ScopeSnapshot;
import com.voltcanary.dashboard.port.DashboardOwnership;
import com.voltcanary.dashboard.sharing.DashboardAudienceRepository;
import com.voltcanary.dashboard.sharing.DashboardAudienceRepository.Audience;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;

/** The number of calls must follow the distinct scopes, not the widgets or the recipients. */
class DashboardBatchTest {

    private static final String AUTHORIZATION = "Bearer test";

    private final ObjectMapper mapper = new ObjectMapper();
    private final UUID workspace = UUID.randomUUID();
    private final DashboardActor actor = new DashboardActor(UUID.randomUUID(), UUID.randomUUID());
    private final DashboardEvidenceReads reads = mock(DashboardEvidenceReads.class);
    private final DashboardOwnership ownership = mock(DashboardOwnership.class);
    private final DefinitionBindings bindings = new DefinitionBindings(ownership, mapper, reads);

    @ParameterizedTest
    @ValueSource(ints = { 1, 24 })
    void widgetsWithOneScopeAskForItOnce(int widgets) {
        UUID device = UUID.randomUUID();
        when(reads.scope(anyString(), any(), any())).thenReturn(readable(device));

        bindings.requireAuthorized(
            AUTHORIZATION,
            actor,
            definition(IntStream.range(0, widgets).mapToObj(index -> device))
        );

        verify(reads, times(1)).scope(anyString(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(ints = { 1, 24 })
    void privateBindingsAreCheckedWithOneRequestForAllDevices(int widgets) {
        when(ownership.readableDevices(anyString(), any(), any())).thenAnswer(call ->
            call.getArgument(1)
        );

        bindings.requireAuthorized(
            AUTHORIZATION,
            actor,
            privateDefinition(Stream.generate(UUID::randomUUID).limit(widgets))
        );

        verify(ownership, times(1)).readableDevices(anyString(), any(), any());
        verify(ownership, times(1)).readableLocations(anyString(), any(), any());
    }

    @Test
    void oneUnreadableDeviceStillStopsAPrivateDefinition() {
        UUID readable = UUID.randomUUID();
        when(ownership.readableDevices(anyString(), any(), any())).thenReturn(Set.of(readable));

        assertThatThrownBy(() ->
            bindings.requireAuthorized(
                AUTHORIZATION,
                actor,
                privateDefinition(Stream.of(readable, UUID.randomUUID()))
            )
        ).isInstanceOf(DashboardFailure.class);
    }

    @Test
    void everyDifferentScopeIsStillChecked() {
        UUID readable = UUID.randomUUID();
        UUID foreign = UUID.randomUUID();
        when(reads.scope(anyString(), any(), any())).thenAnswer(call ->
            call.<Scope>getArgument(2).deviceIds().contains(readable)
                ? readable(readable)
                : readable()
        );

        assertThatThrownBy(() ->
            bindings.requireAuthorized(
                AUTHORIZATION,
                actor,
                definition(Stream.of(readable, readable, foreign))
            )
        ).isInstanceOf(DashboardFailure.class);

        verify(reads, times(2)).scope(anyString(), any(), any());
    }

    @Test
    void anAudienceTakesTheSameNumberOfStatementsForOneAndForManyRecipients() {
        assertThat(audienceStatements(20)).isEqualTo(audienceStatements(1));
    }

    private int audienceStatements(int recipients) {
        var jdbc = mock(JdbcTemplate.class);
        new DashboardAudienceRepository(jdbc).audience(
            UUID.randomUUID(),
            IntStream.range(0, recipients)
                .mapToObj(index ->
                    new Audience(
                        UUID.randomUUID(),
                        DashboardRecipientKind.USER,
                        List.of(DashboardCapability.values())
                    )
                )
                .toList()
        );
        return mockingDetails(jdbc).getInvocations().size();
    }

    private DashboardDefinition definition(Stream<UUID> devices) {
        var context = mapper.createObjectNode();
        context.putObject("scope").put("workspaceId", workspace.toString());
        var widgets = devices.map(this::widget).toList();
        return new DashboardDefinition(1, "Shared", "", context, List.of(), widgets, null);
    }

    private DashboardDefinition privateDefinition(Stream<UUID> devices) {
        var widgets = devices.map(this::widget).toList();
        return new DashboardDefinition(
            1,
            "Private",
            "",
            mapper.createObjectNode(),
            List.of(),
            widgets,
            null
        );
    }

    private Widget widget(UUID device) {
        var binding = mapper
            .createObjectNode()
            .put("mode", "FIXED")
            .put("workspaceId", workspace.toString())
            .put("accountId", actor.accountId().toString());
        binding.putArray("deviceIds").add(device.toString());
        return new Widget("w", "fleet-count", 1, "Count", binding, null, null, null, null);
    }

    private ScopeSnapshot readable(UUID... devices) {
        return new ScopeSnapshot(
            actor.userId(),
            actor.accountId(),
            devices.length,
            devices.length,
            0,
            Stream.of(devices).map(this::device).toList(),
            List.of(),
            false,
            Instant.EPOCH
        );
    }

    private Device device(UUID id) {
        return new Device(
            id,
            "Sensor",
            "FRIDGE",
            null,
            DeviceStatus.ACTIVE,
            null,
            DashboardCadenceSource.SOURCE_CONFIGURATION,
            DashboardFreshnessPolicy.PERIODIC,
            Instant.EPOCH
        );
    }
}
