package com.voltcanary.dashboard.application;

import com.voltcanary.common.business.dashboard.DashboardDataFamily;
import com.voltcanary.common.business.dashboard.WidgetDataKind;
import com.voltcanary.dashboard.application.DashboardCapabilityResolution.Request;
import com.voltcanary.dashboard.contract.ManifestTimeBasis;
import com.voltcanary.dashboard.contract.QueryTypes.Manifest;
import com.voltcanary.dashboard.domain.CapabilityHistoryState;
import com.voltcanary.dashboard.domain.CapabilityObservationState;
import com.voltcanary.dashboard.domain.CapabilityPurpose;
import com.voltcanary.dashboard.domain.CapabilityReadiness;
import com.voltcanary.dashboard.domain.CapabilitySourceFreshness;
import com.voltcanary.dashboard.domain.CapabilityValueType;
import com.voltcanary.dashboard.domain.DashboardDataChoices.Choice;
import com.voltcanary.dashboard.domain.DashboardDataChoices.View;
import com.voltcanary.dashboard.domain.DeviceTypeCodes;
import com.voltcanary.dashboard.port.DashboardCapabilityEvidence;
import com.voltcanary.dashboard.query.WidgetManifests;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Lists what one device can show and the widgets that accept it. */
@Component
@RequiredArgsConstructor
public class DeviceDataChoices {

    private static final String NO_UNIT = "";
    private static final String VARIABLE_METRIC_PREFIX = "var_";

    private final WidgetManifests manifests;

    /** What one choice offers, in the words of its owner. */
    private record Data(
        DashboardDataFamily family,
        String key,
        String label,
        CapabilityValueType type,
        String unit
    ) {}

    private record Observation(
        CapabilityObservationState state,
        CapabilitySourceFreshness freshness,
        Instant recordedAt
    ) {
        private static final Observation UNKNOWN = new Observation(
            CapabilityObservationState.UNKNOWN,
            CapabilitySourceFreshness.UNKNOWN,
            null
        );
    }

    List<Choice> of(UUID id, DashboardCapabilityEvidence.Device device, Request request) {
        var choices = new ArrayList<Choice>();
        addMetrics(choices, id, device, request);
        if (device.type().equals(DeviceTypeCodes.VEHICLE)) {
            for (var source : device.sources()) {
                addPosition(choices, id, source, request);
                addVehicleFields(choices, id, device, source, request);
            }
        }
        choices.add(
            choice(
                id,
                null,
                new Data(
                    DashboardDataFamily.DOMAIN_EVIDENCE,
                    null,
                    "Domain evidence",
                    CapabilityValueType.DOMAIN_FACTS,
                    NO_UNIT
                ),
                Observation.UNKNOWN,
                request
            )
        );
        return choices;
    }

    private void addMetrics(
        List<Choice> choices,
        UUID id,
        DashboardCapabilityEvidence.Device device,
        Request request
    ) {
        for (var metric : device.metrics()) {
            if (metric.name().startsWith(VARIABLE_METRIC_PREFIX)) {
                continue;
            }
            choices.add(
                choice(
                    id,
                    null,
                    new Data(
                        DashboardDataFamily.REGISTERED_NUMERIC_METRIC,
                        metric.name(),
                        metric.name(),
                        CapabilityValueType.NUMBER,
                        metric.unit()
                    ),
                    Observation.UNKNOWN,
                    request
                )
            );
        }
    }

    private void addPosition(
        List<Choice> choices,
        UUID id,
        DashboardCapabilityEvidence.Source source,
        Request request
    ) {
        choices.add(
            choice(
                id,
                source,
                new Data(
                    DashboardDataFamily.RECORDED_VEHICLE_FIELD,
                    null,
                    "Recorded position",
                    CapabilityValueType.COORDINATES,
                    NO_UNIT
                ),
                new Observation(
                    source.freshness() == CapabilitySourceFreshness.NO_DATA
                        ? CapabilityObservationState.EMPTY
                        : CapabilityObservationState.UNKNOWN,
                    source.freshness(),
                    null
                ),
                request
            )
        );
    }

    private void addVehicleFields(
        List<Choice> choices,
        UUID id,
        DashboardCapabilityEvidence.Device device,
        DashboardCapabilityEvidence.Source source,
        Request request
    ) {
        for (var field : device.fields()) {
            if (field.sourceId().equals(source.externalId())) {
                choices.add(
                    choice(
                        id,
                        source,
                        new Data(
                            DashboardDataFamily.RECORDED_VEHICLE_FIELD,
                            field.key(),
                            field.label(),
                            CapabilityValueType.fromVehicle(field.valueType()),
                            field.unit()
                        ),
                        new Observation(
                            field.observed()
                                ? CapabilityObservationState.OBSERVED
                                : CapabilityObservationState.MISSING,
                            source.freshness(),
                            field.recordedAt()
                        ),
                        request
                    )
                );
            }
        }
    }

    private List<View> views(Data data, Request request) {
        DashboardDataFamily family = data.family();
        CapabilityValueType valueType = data.type();
        CapabilityPurpose purpose = request.purpose();
        boolean sourcePeriod =
            request.period() == null || request.period().sourceHistorySupported();
        var result = new ArrayList<View>();
        for (var manifest : manifests.all()) {
            var descriptor = manifest.capabilities();
            if (
                !manifest.supported() ||
                family.widgetKind() != descriptor.dataKind() ||
                !descriptor.valueTypes().contains(valueType)
            ) {
                continue;
            }
            if (
                family == DashboardDataFamily.REGISTERED_NUMERIC_METRIC &&
                !manifest.units().contains(data.unit())
            ) {
                continue;
            }
            if (family == DashboardDataFamily.RECORDED_VEHICLE_FIELD && !sourcePeriod) {
                continue;
            }
            CapabilityPurpose role = role(manifest);
            if (purpose != null && purpose != role) {
                continue;
            }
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
        if (manifest.capabilities().dataKind() == WidgetDataKind.DOMAIN_EVIDENCE) {
            return CapabilityPurpose.DOMAIN;
        }
        if (manifest.capabilities().valueTypes().contains(CapabilityValueType.COORDINATES)) {
            return CapabilityPurpose.MAP;
        }
        return manifest.timeBasis() == ManifestTimeBasis.SNAPSHOT
            ? CapabilityPurpose.CURRENT
            : CapabilityPurpose.HISTORY;
    }

    private Choice choice(
        UUID device,
        DashboardCapabilityEvidence.Source source,
        Data data,
        Observation observation,
        Request request
    ) {
        UUID sourceId = source == null ? null : source.id();
        return new Choice(
            identity(
                List.of(
                    device.toString(),
                    String.valueOf(sourceId),
                    data.family().name(),
                    String.valueOf(data.key()),
                    data.type().wireValue(),
                    data.unit()
                ).toString()
            ),
            device,
            sourceId,
            source == null ? null : source.externalId(),
            data.family(),
            data.key(),
            data.label(),
            data.type(),
            data.unit(),
            observation.state(),
            observation.freshness(),
            CapabilityHistoryState.UNKNOWN,
            observation.recordedAt(),
            views(data, request)
        );
    }

    static String identity(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)).toString();
    }
}
