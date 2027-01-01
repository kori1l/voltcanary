package com.voltcanary.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.business.dashboard.DashboardDataFamily;
import com.voltcanary.dashboard.application.DashboardCapabilityResolution;
import com.voltcanary.dashboard.application.DashboardCapabilityResolution.DataSelection;
import com.voltcanary.dashboard.application.DeviceDataChoices;
import com.voltcanary.dashboard.domain.CapabilityDiagnosticCode;
import com.voltcanary.dashboard.domain.CapabilityHistoryState;
import com.voltcanary.dashboard.domain.CapabilityObservationState;
import com.voltcanary.dashboard.domain.CapabilityPeriod;
import com.voltcanary.dashboard.domain.CapabilityPurpose;
import com.voltcanary.dashboard.domain.CapabilityReadiness;
import com.voltcanary.dashboard.domain.CapabilitySourceFreshness;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardDataChoices;
import com.voltcanary.dashboard.domain.DashboardDataChoices.Choice;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.VehicleFieldValueType;
import com.voltcanary.dashboard.port.DashboardCapabilityEvidence;
import com.voltcanary.dashboard.port.DashboardCapabilityEvidence.Field;
import com.voltcanary.dashboard.port.DashboardCapabilityEvidence.Source;
import com.voltcanary.dashboard.port.DashboardOwnership;
import com.voltcanary.dashboard.port.TemplateDeviceCatalogue.Metric;
import com.voltcanary.dashboard.query.WidgetManifests;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.assertj.core.api.Assertions;
import org.assertj.core.api.ThrowableAssert;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class DashboardCapabilityResolutionTest {

    @ParameterizedTest
    @EnumSource(value = CapabilityPeriod.class, names = { "LAST_7_DAYS", "LAST_30_DAYS" })
    void longerPeriodsKeepMetricHistoryButDoNotAdvertiseRecordedVehicleViews(
        CapabilityPeriod period
    ) {
        given(
            List.of(new Source(source, "recorded", CapabilitySourceFreshness.FRESH)),
            List.of(field("doors", "boolean", true)),
            List.of(new Metric("power", "W"))
        );
        var result = resolver.resolve(
            actor,
            "auth",
            new DashboardCapabilityResolution.Request(
                List.of(device),
                period,
                CapabilityPurpose.HISTORY
            )
        );
        assertThat(result.choices()).noneMatch(
            choice -> choice.family() == DashboardDataFamily.RECORDED_VEHICLE_FIELD
        );
        assertThat(result.choices()).anySatisfy(choice -> {
            assertThat(choice.family()).isEqualTo(DashboardDataFamily.REGISTERED_NUMERIC_METRIC);
            assertThat(choice.views()).anyMatch(view -> view.widgetType().equals("time-series"));
        });
    }

    @Test
    void typedFamiliesKeepExistingChoiceIdentityBytes() {
        UUID fixedDevice = UUID.fromString("00000000-0000-0000-0000-000000000001");
        when(evidence.read("auth", fixedDevice)).thenReturn(
            new DashboardCapabilityEvidence.Device(
                fixedDevice,
                "Fixture",
                "SENSOR",
                List.of(new Metric("power", "W")),
                List.of(),
                List.of()
            )
        );
        var result = resolver.resolve(
            actor,
            "auth",
            new DashboardCapabilityResolution.Request(
                List.of(fixedDevice),
                CapabilityPeriod.LAST_1_HOUR,
                null
            )
        );
        var metric = result
            .choices()
            .stream()
            .filter(choice -> choice.family() == DashboardDataFamily.REGISTERED_NUMERIC_METRIC)
            .findFirst()
            .orElseThrow();
        assertThat(metric.choiceId()).isEqualTo("be24ca19-3880-37d0-9f00-182c213c9b07");
    }

    private final DashboardOwnership ownership = mock(DashboardOwnership.class);
    private final DashboardCapabilityEvidence evidence = mock(DashboardCapabilityEvidence.class);
    private final DashboardActor actor = new DashboardActor(UUID.randomUUID(), UUID.randomUUID());
    private final UUID device = UUID.randomUUID(),
        source = UUID.randomUUID();
    private final WidgetManifests manifests = new WidgetManifests();
    private final DashboardCapabilityResolution resolver = new DashboardCapabilityResolution(
        ownership,
        evidence,
        manifests,
        new DeviceDataChoices(manifests)
    );

    @BeforeEach
    void permit() {
        when(ownership.readableDevices(eq("auth"), any(), eq(actor))).thenAnswer(call ->
            call.getArgument(1)
        );
    }

    private Field field(String key, String type, boolean observed) {
        return new Field(
            key,
            key,
            VehicleFieldValueType.fromWire(type),
            "",
            "recorded",
            observed,
            Instant.parse("2026-10-23T10:00:00Z")
        );
    }

    private void given(List<Source> sources, List<Field> fields, List<Metric> metrics) {
        when(evidence.read("auth", device)).thenReturn(
            new DashboardCapabilityEvidence.Device(
                device,
                "Vehicle",
                "VEHICLE",
                metrics,
                sources,
                fields
            )
        );
    }

    private DashboardDataChoices.Resolution resolve(CapabilityPurpose purpose) {
        return resolver.resolve(
            actor,
            "auth",
            new DashboardCapabilityResolution.Request(
                List.of(device),
                CapabilityPeriod.LAST_1_HOUR,
                purpose
            )
        );
    }

    @Test
    void booleanAndTextUseRecordedIdentityAndDescriptorViewRules() {
        given(
            List.of(new Source(source, "recorded", CapabilitySourceFreshness.STALE)),
            List.of(field("doors", "boolean", true), field("stop", "string", true)),
            List.of()
        );
        var result = resolve(null);
        Choice doors = result
            .choices()
            .stream()
            .filter(c -> "doors".equals(c.key()))
            .findFirst()
            .orElseThrow();
        assertThat(doors.family()).isEqualTo(DashboardDataFamily.RECORDED_VEHICLE_FIELD);
        assertThat(doors.currentStatus()).isEqualTo(CapabilityObservationState.OBSERVED);
        assertThat(doors.sourceFreshness()).isEqualTo(CapabilitySourceFreshness.STALE);
        assertThat(doors.historyStatus()).isEqualTo(CapabilityHistoryState.UNKNOWN);
        assertThat(doors.views()).anySatisfy(v -> {
            assertThat(v.widgetType()).isEqualTo("vehicle-timeline");
            assertThat(v.visualizations()).contains("line", "list");
        });
        Choice stop = result
            .choices()
            .stream()
            .filter(c -> "stop".equals(c.key()))
            .findFirst()
            .orElseThrow();
        assertThat(stop.views())
            .filteredOn(v -> v.widgetType().equals("vehicle-timeline"))
            .allSatisfy(v -> assertThat(v.visualizations()).containsExactly("list"));
        assertThatThrownBy(() ->
            resolver.requireCompatible(
                result,
                List.of(device),
                DataSelection.builder()
                    .widgetType("vehicle-timeline")
                    .source(source)
                    .field("stop")
                    .visualization("line")
                    .build()
            )
        ).isInstanceOf(DashboardFailure.class);
    }

    @Test
    void sourcesAreNotCollapsedAndUnselectedAmbiguityCannotPrepare() {
        UUID other = UUID.randomUUID();
        given(
            List.of(
                new Source(source, "recorded", CapabilitySourceFreshness.FRESH),
                new Source(other, "other", CapabilitySourceFreshness.FRESH)
            ),
            List.of(
                field("doors", "boolean", true),
                new Field(
                    "doors",
                    "doors",
                    VehicleFieldValueType.BOOLEAN,
                    "",
                    "other",
                    true,
                    Instant.now()
                )
            ),
            List.of()
        );
        var result = resolve(CapabilityPurpose.HISTORY);
        assertThat(result.diagnostics()).anySatisfy(d ->
            assertThat(d.code()).isEqualTo(CapabilityDiagnosticCode.AMBIGUOUS_SOURCE)
        );
        assertThatThrownBy(() ->
            resolver.requireCompatible(
                result,
                List.of(device),
                DataSelection.builder()
                    .widgetType("vehicle-timeline")
                    .field("doors")
                    .visualization("line")
                    .build()
            )
        )
            .isInstanceOf(DashboardFailure.class)
            .hasMessageContaining("source explicitly");
        resolver.requireCompatible(
            result,
            List.of(device),
            DataSelection.builder()
                .widgetType("vehicle-timeline")
                .source(other)
                .field("doors")
                .visualization("line")
                .build()
        );
    }

    @Test
    void metadataTypeDriftInvalidatesOldViewAndChoiceIdentity() {
        given(
            List.of(new Source(source, "recorded", CapabilitySourceFreshness.FRESH)),
            List.of(field("state", "number", true)),
            List.of()
        );
        var old = resolve(CapabilityPurpose.HISTORY);
        given(
            List.of(new Source(source, "recorded", CapabilitySourceFreshness.FRESH)),
            List.of(field("state", "string", true)),
            List.of()
        );
        var current = resolve(CapabilityPurpose.HISTORY);
        assertThat(current.choices().getFirst().choiceId()).isNotEqualTo(
            old.choices().getFirst().choiceId()
        );
        assertThatThrownBy(() ->
            resolver.requireCompatible(
                current,
                List.of(device),
                DataSelection.builder()
                    .widgetType("vehicle-timeline")
                    .source(source)
                    .field("state")
                    .visualization("line")
                    .build()
            )
        ).isInstanceOf(DashboardFailure.class);
        given(
            List.of(new Source(source, "recorded", CapabilitySourceFreshness.FRESH)),
            List.of(field("state", "boolean", true)),
            List.of()
        );
        var booleanType = resolve(CapabilityPurpose.HISTORY);
        resolver.requireCompatible(
            booleanType,
            List.of(device),
            DataSelection.builder()
                .widgetType("vehicle-timeline")
                .source(source)
                .field("state")
                .visualization("line")
                .build()
        );
        assertThatThrownBy(() ->
            resolver.requireCompatible(
                booleanType,
                List.of(device),
                DataSelection.builder()
                    .widgetType("vehicle-timeline")
                    .source(source)
                    .field("state")
                    .visualization("line")
                    .expectedChoiceId(old.choices().getFirst().choiceId())
                    .build()
            )
        ).isInstanceOf(DashboardFailure.class);
    }

    @Test
    void metadataWithoutValueRetainsCapabilityAndDoesNotInventHistorySamples() {
        given(
            List.of(new Source(source, "recorded", CapabilitySourceFreshness.NO_DATA)),
            List.of(field("state", "boolean", false)),
            List.of()
        );
        var result = resolve(CapabilityPurpose.CURRENT);
        assertThat(result.choices())
            .singleElement()
            .satisfies(c -> {
                assertThat(c.currentStatus()).isEqualTo(CapabilityObservationState.MISSING);
                assertThat(c.historyStatus()).isEqualTo(CapabilityHistoryState.UNKNOWN);
            });
        resolver.requireCompatible(
            result,
            List.of(device),
            DataSelection.builder()
                .widgetType("vehicle-value")
                .source(source)
                .field("state")
                .build()
        );
    }

    @Test
    void numericMeasurementsNeverProveEnergyOrTariffSemantics() {
        given(List.of(), List.of(), List.of(new Metric("consumption", "W")));
        var result = resolve(null);
        var metric = result
            .choices()
            .stream()
            .filter(c -> c.family() == DashboardDataFamily.REGISTERED_NUMERIC_METRIC)
            .findFirst()
            .orElseThrow();
        assertThat(metric.views()).allSatisfy(v ->
            assertThat(v.widgetType()).isIn("latest-value", "time-series", "metric-summary")
        );
        assertThat(
            result
                .choices()
                .stream()
                .filter(c -> c.family() == DashboardDataFamily.DOMAIN_EVIDENCE)
                .flatMap(c -> c.views().stream())
        ).allSatisfy(v -> {
            assertThat(v.readiness()).isEqualTo(CapabilityReadiness.REQUIRES_CONFIGURATION);
            assertThat(v.requirements()).isNotEmpty();
        });
        assertThatThrownBy(() ->
            resolver.requireCompatible(
                result,
                List.of(device),
                DataSelection.builder()
                    .widgetType("time-series")
                    .metric("consumption")
                    .unit("kW")
                    .visualization("line")
                    .build()
            )
        ).isInstanceOf(DashboardFailure.class);
    }

    @Test
    void aSharedChartAcceptsADeviceWithoutReadingsButNotOneWithAnotherUnit() {
        var second = UUID.randomUUID();
        given(List.of(), List.of(), List.of(new Metric("temperatureC", "C")));
        for (var secondMetrics : List.of(
            List.<Metric>of(),
            List.of(new Metric("temperatureC", "F"))
        )) {
            when(evidence.read("auth", second)).thenReturn(
                new DashboardCapabilityEvidence.Device(
                    second,
                    "Second",
                    "FRIDGE",
                    secondMetrics,
                    List.of(),
                    List.of()
                )
            );
            var result = resolver.resolve(
                actor,
                "auth",
                new DashboardCapabilityResolution.Request(
                    List.of(device, second),
                    CapabilityPeriod.LAST_1_HOUR,
                    null
                )
            );
            assertThat(result.choices()).anyMatch(
                choice ->
                    choice.deviceId().equals(second) &&
                    choice.family() == DashboardDataFamily.DOMAIN_EVIDENCE
            );
            ThrowableAssert.ThrowingCallable check = () ->
                resolver.requireCompatible(
                    result,
                    List.of(device, second),
                    DataSelection.builder()
                        .widgetType("time-series")
                        .metric("temperatureC")
                        .unit("C")
                        .visualization("line")
                        .build()
                );
            if (secondMetrics.isEmpty()) {
                Assertions.assertThatCode(check).doesNotThrowAnyException();
            } else {
                assertThatThrownBy(check).isInstanceOf(DashboardFailure.class);
            }
        }
    }

    @Test
    void deniesBeforeAnyEvidenceReadAndPropagatesDependencies() {
        when(ownership.readableDevices("auth", Set.of(device), actor)).thenReturn(Set.of());
        assertThatThrownBy(() -> resolve(null))
            .isInstanceOf(DashboardFailure.class)
            .hasMessageContaining("unavailable");
        verifyNoInteractions(evidence);
        when(ownership.readableDevices("auth", Set.of(device), actor)).thenReturn(Set.of(device));
        when(evidence.read("auth", device)).thenThrow(
            new DashboardFailure(DashboardFailureCode.DEPENDENCY_UNAVAILABLE, "offline")
        );
        assertThatThrownBy(() -> resolve(null))
            .isInstanceOf(DashboardFailure.class)
            .hasMessage("offline");
    }

    @Test
    void narrowingAndPeriodLimitsDoNotSilentlyTruncate() {
        given(
            List.of(),
            List.of(),
            IntStream.range(0, 201)
                .mapToObj(i -> new Metric("m" + i, "W"))
                .toList()
        );
        assertThatThrownBy(() -> resolve(null))
            .isInstanceOf(DashboardFailure.class)
            .hasMessageContaining("Narrow");
        assertThatThrownBy(() ->
            new ObjectMapper().readValue(
                "{\"deviceIds\":[\"" + device + "\"],\"period\":\"ANY\"}",
                DashboardCapabilityResolution.Request.class
            )
        ).isInstanceOf(JsonMappingException.class);
    }
}
