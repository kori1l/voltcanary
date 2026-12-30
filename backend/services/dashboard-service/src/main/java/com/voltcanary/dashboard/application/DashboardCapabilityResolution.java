package com.voltcanary.dashboard.application;

import com.voltcanary.common.business.dashboard.DashboardDataFamily;
import com.voltcanary.common.business.dashboard.WidgetDataKind;
import com.voltcanary.dashboard.contract.ManifestTimeBasis;
import com.voltcanary.dashboard.contract.QueryTypes.Manifest;
import com.voltcanary.dashboard.domain.CapabilityHistoryState;
import com.voltcanary.dashboard.domain.CapabilityObservationState;
import com.voltcanary.dashboard.domain.CapabilityPeriod;
import com.voltcanary.dashboard.domain.CapabilityPurpose;
import com.voltcanary.dashboard.domain.CapabilityReadiness;
import com.voltcanary.dashboard.domain.CapabilitySourceFreshness;
import com.voltcanary.dashboard.domain.CapabilityValueType;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardDataChoices.Choice;
import com.voltcanary.dashboard.domain.DashboardDataChoices.Diagnostic;
import com.voltcanary.dashboard.domain.DashboardDataChoices.Resolution;
import com.voltcanary.dashboard.domain.DashboardDataChoices.View;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.port.DashboardCapabilityEvidence;
import com.voltcanary.dashboard.port.DashboardOwnership;
import com.voltcanary.dashboard.query.WidgetManifests;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Request-scoped capability resolution. The ordinary preparation remains the final authority. */
@Service
@RequiredArgsConstructor
public class DashboardCapabilityResolution {

    public record Request(
        List<UUID> deviceIds,
        CapabilityPeriod period,
        CapabilityPurpose purpose
    ) {}

    private static final int MAX_SELECTED_DEVICES = 20;
    private static final int MAX_DATA_CHOICES = 200;
    private static final int UNIQUE_DATA_MATCH = 1;
    private static final int DESCRIPTOR_VERSION = 1;
    private static final int WIDGET_MANIFEST_VERSION = 1;
    private static final String VARIABLE_METRIC_PREFIX = "var_";
    private final DashboardOwnership ownership;
    private final DashboardCapabilityEvidence evidence;
    private final WidgetManifests manifests;

    public Resolution resolve(DashboardActor actor, String authorization, Request request) {
        if (
            request == null ||
            request.deviceIds() == null ||
            request.deviceIds().isEmpty() ||
            request.deviceIds().size() > MAX_SELECTED_DEVICES ||
            request.deviceIds().stream().anyMatch(java.util.Objects::isNull) ||
            Set.copyOf(request.deviceIds()).size() != request.deviceIds().size()
        ) {
            throw new DashboardFailure(
                "VALIDATION_ERROR",
                "Choose between one and " +
                    MAX_SELECTED_DEVICES +
                    " devices, a supported period and purpose"
            );
        }
        for (UUID id : request.deviceIds())
            if (!ownership.canReadDevice(authorization, id, actor)) {
                throw new DashboardFailure("NOT_FOUND", "Selected device is unavailable");
            }
        var choices = new ArrayList<Choice>();
        var diagnostics = new ArrayList<Diagnostic>();
        boolean sourcePeriod =
            request.period() == null || request.period().sourceHistorySupported();
        for (UUID id : request.deviceIds()) {
            var device = evidence.read(authorization, id);
            for (var metric : device.metrics()) {
                if (metric.name().startsWith(VARIABLE_METRIC_PREFIX)) continue;
                choices.add(
                    choice(
                        id,
                        null,
                        null,
                        DashboardDataFamily.REGISTERED_NUMERIC_METRIC,
                        metric.name(),
                        metric.name(),
                        CapabilityValueType.NUMBER,
                        metric.unit(),
                        CapabilityObservationState.UNKNOWN,
                        CapabilitySourceFreshness.UNKNOWN,
                        null,
                        views(
                            DashboardDataFamily.REGISTERED_NUMERIC_METRIC,
                            CapabilityValueType.NUMBER,
                            metric.unit(),
                            sourcePeriod,
                            request.purpose()
                        )
                    )
                );
            }
            if (device.type().equals("VEHICLE")) for (var source : device.sources()) {
                choices.add(
                    choice(
                        id,
                        source.id(),
                        source.externalId(),
                        DashboardDataFamily.RECORDED_VEHICLE_FIELD,
                        null,
                        "Recorded position",
                        CapabilityValueType.COORDINATES,
                        "",
                        source.freshness() == CapabilitySourceFreshness.NO_DATA
                            ? CapabilityObservationState.EMPTY
                            : CapabilityObservationState.UNKNOWN,
                        source.freshness(),
                        null,
                        views(
                            DashboardDataFamily.RECORDED_VEHICLE_FIELD,
                            CapabilityValueType.COORDINATES,
                            "",
                            sourcePeriod,
                            request.purpose()
                        )
                    )
                );
                for (var field : device.fields())
                    if (field.sourceId().equals(source.externalId())) {
                        choices.add(
                            choice(
                                id,
                                source.id(),
                                source.externalId(),
                                DashboardDataFamily.RECORDED_VEHICLE_FIELD,
                                field.key(),
                                field.label(),
                                CapabilityValueType.fromVehicle(field.valueType()),
                                field.unit(),
                                field.observed()
                                    ? CapabilityObservationState.OBSERVED
                                    : CapabilityObservationState.MISSING,
                                source.freshness(),
                                field.recordedAt(),
                                views(
                                    DashboardDataFamily.RECORDED_VEHICLE_FIELD,
                                    CapabilityValueType.fromVehicle(field.valueType()),
                                    field.unit(),
                                    sourcePeriod,
                                    request.purpose()
                                )
                            )
                        );
                    }
            }
            choices.add(
                choice(
                    id,
                    null,
                    null,
                    DashboardDataFamily.DOMAIN_EVIDENCE,
                    null,
                    "Domain evidence",
                    CapabilityValueType.DOMAIN_FACTS,
                    "",
                    CapabilityObservationState.UNKNOWN,
                    CapabilitySourceFreshness.UNKNOWN,
                    null,
                    views(
                        DashboardDataFamily.DOMAIN_EVIDENCE,
                        CapabilityValueType.DOMAIN_FACTS,
                        "",
                        sourcePeriod,
                        request.purpose()
                    )
                )
            );
        }
        if (request.purpose() == null) for (var choice : choices)
            if (choice.views().isEmpty()) {
                diagnostics.add(
                    new Diagnostic(
                        "UNSUPPORTED_DATA_OR_PERIOD",
                        choice.deviceId(),
                        choice.key(),
                        List.of(choice.choiceId()),
                        "No supported widget for this declared type/unit and period"
                    )
                );
            }
        choices.removeIf(choice -> choice.views().isEmpty());
        if (choices.size() > MAX_DATA_CHOICES) throw new DashboardFailure(
            "LIMIT_EXCEEDED",
            "Narrow the selection or requested purpose; more than " +
                MAX_DATA_CHOICES +
                " data choices"
        );
        for (var choice : choices)
            if (choice.sourceId() != null) {
                var matches = choices
                    .stream()
                    .filter(
                        other ->
                            other.deviceId().equals(choice.deviceId()) &&
                            other.family() == choice.family() &&
                            (java.util.Objects.equals(choice.key(), other.key()) ||
                                choice.label().equals(other.label()))
                    )
                    .map(Choice::choiceId)
                    .distinct()
                    .sorted()
                    .toList();
                if (
                    matches.size() > UNIQUE_DATA_MATCH &&
                    diagnostics
                        .stream()
                        .noneMatch(
                            d ->
                                choice.deviceId().equals(d.deviceId()) &&
                                java.util.Objects.equals(choice.key(), d.key())
                        )
                ) {
                    diagnostics.add(
                        new Diagnostic(
                            "AMBIGUOUS_SOURCE",
                            choice.deviceId(),
                            choice.key(),
                            matches,
                            "Choose the recorded source explicitly"
                        )
                    );
                }
            }
        if (choices.isEmpty()) diagnostics.add(
            new Diagnostic(
                "NO_KNOWN_CAPABILITY",
                null,
                null,
                List.of(),
                "No compatible metadata; absence is not a zero reading"
            )
        );
        String snapshot = identity(choices.toString());
        return new Resolution(
            DESCRIPTOR_VERSION,
            snapshot,
            List.copyOf(choices),
            List.copyOf(diagnostics)
        );
    }

    private List<View> views(
        DashboardDataFamily family,
        CapabilityValueType valueType,
        String unit,
        boolean sourcePeriod,
        CapabilityPurpose purpose
    ) {
        var result = new ArrayList<View>();
        for (var manifest : manifests.all()) {
            var descriptor = manifest.capabilities();
            if (
                !manifest.supported() ||
                family.widgetKind() != descriptor.dataKind() ||
                !descriptor.valueTypes().contains(valueType)
            ) continue;
            if (
                family == DashboardDataFamily.REGISTERED_NUMERIC_METRIC &&
                !manifest.units().contains(unit)
            ) continue;
            if (family == DashboardDataFamily.RECORDED_VEHICLE_FIELD && !sourcePeriod) continue;
            CapabilityPurpose role = role(manifest);
            if (purpose != null && purpose != role) continue;
            var visualizations = descriptor
                .visualizations()
                .stream()
                .filter(view ->
                    descriptor
                        .visualizationValueTypes()
                        .getOrDefault(view, List.of())
                        .contains(valueType)
                )
                .toList();
            boolean needsConfiguration = family == DashboardDataFamily.DOMAIN_EVIDENCE;
            result.add(
                new View(
                    manifest.type(),
                    manifest.typeVersion(),
                    role,
                    visualizations,
                    manifest.reducers().stream().map(Enum::name).toList(),
                    needsConfiguration
                        ? CapabilityReadiness.REQUIRES_CONFIGURATION
                        : CapabilityReadiness.COMPATIBLE,
                    needsConfiguration
                        ? List.of(
                              "Ordinary widget configuration and semantic validation; data presence alone is insufficient"
                          )
                        : List.of()
                )
            );
        }
        return List.copyOf(result);
    }

    private CapabilityPurpose role(Manifest manifest) {
        if (
            manifest.capabilities().dataKind() == WidgetDataKind.DOMAIN_EVIDENCE
        ) return CapabilityPurpose.DOMAIN;
        if (
            manifest.capabilities().valueTypes().contains(CapabilityValueType.COORDINATES)
        ) return CapabilityPurpose.MAP;
        return manifest.timeBasis() == ManifestTimeBasis.SNAPSHOT
            ? CapabilityPurpose.CURRENT
            : CapabilityPurpose.HISTORY;
    }

    private Choice choice(
        UUID device,
        UUID source,
        String external,
        DashboardDataFamily family,
        String key,
        String label,
        CapabilityValueType type,
        String unit,
        CapabilityObservationState current,
        CapabilitySourceFreshness freshness,
        java.time.Instant recordedAt,
        List<View> views
    ) {
        return new Choice(
            identity(
                List.of(
                    device.toString(),
                    String.valueOf(source),
                    family.name(),
                    String.valueOf(key),
                    type.wireValue(),
                    unit
                ).toString()
            ),
            device,
            source,
            external,
            family,
            key,
            label,
            type,
            unit,
            current,
            freshness,
            CapabilityHistoryState.UNKNOWN,
            recordedAt,
            views
        );
    }

    private String identity(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)).toString();
    }

    public void requireCompatible(
        Resolution resolution,
        String type,
        List<UUID> devices,
        UUID source,
        String metric,
        String unit,
        String field,
        String visualization
    ) {
        requireCompatible(
            resolution,
            type,
            devices,
            source,
            metric,
            unit,
            field,
            visualization,
            null
        );
    }

    public void requireCompatible(
        Resolution resolution,
        String type,
        List<UUID> devices,
        UUID source,
        String metric,
        String unit,
        String field,
        String visualization,
        String expectedChoiceId
    ) {
        var manifest = manifests
            .find(type, WIDGET_MANIFEST_VERSION)
            .orElseThrow(() -> new DashboardFailure("VALIDATION_ERROR", "Unsupported widget"));
        WidgetDataKind family = manifest.capabilities().dataKind();
        if (
            family == WidgetDataKind.DOMAIN_EVIDENCE || family == WidgetDataKind.OPERATOR_TEXT
        ) return;
        for (UUID device : devices) {
            var matches = resolution
                .choices()
                .stream()
                .filter(
                    choice ->
                        choice.deviceId().equals(device) &&
                        choice.family().widgetKind() == family &&
                        (expectedChoiceId == null || expectedChoiceId.equals(choice.choiceId())) &&
                        (source == null || source.equals(choice.sourceId())) &&
                        (family == WidgetDataKind.REGISTERED_NUMERIC_METRIC
                            ? java.util.Objects.equals(metric, choice.key()) &&
                              java.util.Objects.equals(unit, choice.unit())
                            : java.util.Objects.equals(field, choice.key()))
                )
                .filter(choice ->
                    choice
                        .views()
                        .stream()
                        .anyMatch(
                            view ->
                                view.widgetType().equals(type) &&
                                (visualization == null ||
                                    view.visualizations().contains(visualization))
                        )
                )
                .toList();
            // A shared chart may already name a device that has not sent its first reading.
            if (
                matches.isEmpty() &&
                family == WidgetDataKind.REGISTERED_NUMERIC_METRIC &&
                awaitsFirstReading(resolution, device) &&
                devices.stream().anyMatch(other -> offers(resolution, other, metric, unit))
            ) continue;
            if (matches.size() != UNIQUE_DATA_MATCH) {
                throw new DashboardFailure(
                    "VALIDATION_ERROR",
                    matches.size() > UNIQUE_DATA_MATCH
                        ? "Choose a source explicitly; multiple exact recorded fields match"
                        : "Widget data or view is incompatible with current authorized metadata",
                    "widgets.data"
                );
            }
        }
    }

    /** Domain evidence is offered for every device, so only a registered metric proves a reading. */
    private static boolean awaitsFirstReading(Resolution resolution, UUID device) {
        return resolution
            .choices()
            .stream()
            .noneMatch(
                choice ->
                    choice.deviceId().equals(device) &&
                    choice.family().widgetKind() == WidgetDataKind.REGISTERED_NUMERIC_METRIC
            );
    }

    private static boolean offers(
        Resolution resolution,
        UUID device,
        String metric,
        String unit
    ) {
        return resolution
            .choices()
            .stream()
            .anyMatch(
                choice ->
                    choice.deviceId().equals(device) &&
                    choice.family().widgetKind() == WidgetDataKind.REGISTERED_NUMERIC_METRIC &&
                    java.util.Objects.equals(metric, choice.key()) &&
                    java.util.Objects.equals(unit, choice.unit())
            );
    }
}
