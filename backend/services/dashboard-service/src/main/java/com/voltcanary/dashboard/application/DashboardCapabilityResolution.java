package com.voltcanary.dashboard.application;

import com.voltcanary.common.business.dashboard.WidgetDataKind;
import com.voltcanary.dashboard.domain.CapabilityDiagnosticCode;
import com.voltcanary.dashboard.domain.CapabilityPeriod;
import com.voltcanary.dashboard.domain.CapabilityPurpose;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardDataChoices.Choice;
import com.voltcanary.dashboard.domain.DashboardDataChoices.Diagnostic;
import com.voltcanary.dashboard.domain.DashboardDataChoices.Resolution;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.port.DashboardCapabilityEvidence;
import com.voltcanary.dashboard.port.DashboardOwnership;
import com.voltcanary.dashboard.query.WidgetManifests;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.Builder;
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

    /** What a widget wants to show; a null part is not restricted. */
    @Builder
    public record DataSelection(
        String widgetType,
        UUID source,
        String metric,
        String unit,
        String field,
        String visualization,
        String expectedChoiceId
    ) {}

    private static final int MAX_SELECTED_DEVICES = 20;
    private static final int MAX_DATA_CHOICES = 200;
    private static final int UNIQUE_DATA_MATCH = 1;
    private static final int DESCRIPTOR_VERSION = 1;
    private static final int WIDGET_MANIFEST_VERSION = 1;
    private final DashboardOwnership ownership;
    private final DashboardCapabilityEvidence evidence;
    private final WidgetManifests manifests;
    private final DeviceDataChoices dataChoices;

    public Resolution resolve(DashboardActor actor, String authorization, Request request) {
        requireBounded(request);
        var selected = Set.copyOf(request.deviceIds());
        if (!ownership.readableDevices(authorization, selected, actor).containsAll(selected)) {
            throw new DashboardFailure(
                DashboardFailureCode.NOT_FOUND,
                "Selected device is unavailable"
            );
        }
        var choices = new ArrayList<Choice>();
        for (UUID id : request.deviceIds()) {
            choices.addAll(dataChoices.of(id, evidence.read(authorization, id), request));
        }
        var diagnostics = new ArrayList<Diagnostic>();
        if (request.purpose() == null) {
            diagnostics.addAll(unsupported(choices));
        }
        choices.removeIf(choice -> choice.views().isEmpty());
        if (choices.size() > MAX_DATA_CHOICES) {
            throw new DashboardFailure(
                DashboardFailureCode.LIMIT_EXCEEDED,
                "Narrow the selection or requested purpose; more than " +
                    MAX_DATA_CHOICES +
                    " data choices"
            );
        }
        addAmbiguousSources(diagnostics, choices);
        if (choices.isEmpty()) {
            diagnostics.add(
                new Diagnostic(
                    CapabilityDiagnosticCode.NO_KNOWN_CAPABILITY,
                    null,
                    null,
                    List.of(),
                    "No compatible metadata; absence is not a zero reading"
                )
            );
        }
        return new Resolution(
            DESCRIPTOR_VERSION,
            DeviceDataChoices.identity(choices.toString()),
            List.copyOf(choices),
            List.copyOf(diagnostics)
        );
    }

    private static void requireBounded(Request request) {
        if (
            request == null ||
            request.deviceIds() == null ||
            request.deviceIds().isEmpty() ||
            request.deviceIds().size() > MAX_SELECTED_DEVICES ||
            request.deviceIds().stream().anyMatch(Objects::isNull) ||
            Set.copyOf(request.deviceIds()).size() != request.deviceIds().size()
        ) {
            throw new DashboardFailure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Choose between one and " +
                    MAX_SELECTED_DEVICES +
                    " devices, a supported period and purpose"
            );
        }
    }

    private static List<Diagnostic> unsupported(List<Choice> choices) {
        return choices
            .stream()
            .filter(choice -> choice.views().isEmpty())
            .map(choice ->
                new Diagnostic(
                    CapabilityDiagnosticCode.UNSUPPORTED_DATA_OR_PERIOD,
                    choice.deviceId(),
                    choice.key(),
                    List.of(choice.choiceId()),
                    "No supported widget for this declared type/unit and period"
                )
            )
            .toList();
    }

    /** One diagnostic for each value that several recorded sources of a device offer. */
    private static void addAmbiguousSources(List<Diagnostic> diagnostics, List<Choice> choices) {
        for (var choice : choices) {
            if (choice.sourceId() == null) {
                continue;
            }
            var matches = choices
                .stream()
                .filter(
                    other ->
                        other.deviceId().equals(choice.deviceId()) &&
                        other.family() == choice.family() &&
                        (Objects.equals(choice.key(), other.key()) ||
                            choice.label().equals(other.label()))
                )
                .map(Choice::choiceId)
                .distinct()
                .sorted()
                .toList();
            boolean reported = diagnostics
                .stream()
                .anyMatch(
                    d ->
                        choice.deviceId().equals(d.deviceId()) &&
                        Objects.equals(choice.key(), d.key())
                );
            if (matches.size() > UNIQUE_DATA_MATCH && !reported) {
                diagnostics.add(
                    new Diagnostic(
                        CapabilityDiagnosticCode.AMBIGUOUS_SOURCE,
                        choice.deviceId(),
                        choice.key(),
                        matches,
                        "Choose the recorded source explicitly"
                    )
                );
            }
        }
    }

    public void requireCompatible(Resolution resolution, List<UUID> devices, DataSelection wanted) {
        var manifest = manifests
            .find(wanted.widgetType(), WIDGET_MANIFEST_VERSION)
            .orElseThrow(() ->
                new DashboardFailure(DashboardFailureCode.VALIDATION_ERROR, "Unsupported widget")
            );
        WidgetDataKind family = manifest.capabilities().dataKind();
        if (family == WidgetDataKind.DOMAIN_EVIDENCE || family == WidgetDataKind.OPERATOR_TEXT) {
            return;
        }
        for (UUID device : devices) {
            var matches = resolution
                .choices()
                .stream()
                .filter(
                    choice ->
                        choice.deviceId().equals(device) &&
                        choice.family().widgetKind() == family &&
                        (wanted.expectedChoiceId() == null ||
                            wanted.expectedChoiceId().equals(choice.choiceId())) &&
                        (wanted.source() == null || wanted.source().equals(choice.sourceId())) &&
                        (family == WidgetDataKind.REGISTERED_NUMERIC_METRIC
                            ? Objects.equals(wanted.metric(), choice.key()) &&
                              Objects.equals(wanted.unit(), choice.unit())
                            : Objects.equals(wanted.field(), choice.key()))
                )
                .filter(choice ->
                    choice
                        .views()
                        .stream()
                        .anyMatch(
                            view ->
                                view.widgetType().equals(wanted.widgetType()) &&
                                (wanted.visualization() == null ||
                                    view.visualizations().contains(wanted.visualization()))
                        )
                )
                .toList();
            // A shared chart may already name a device that has not sent its first reading.
            if (
                matches.isEmpty() &&
                family == WidgetDataKind.REGISTERED_NUMERIC_METRIC &&
                awaitsFirstReading(resolution, device) &&
                devices
                    .stream()
                    .anyMatch(other -> offers(resolution, other, wanted.metric(), wanted.unit()))
            ) {
                continue;
            }
            if (matches.size() != UNIQUE_DATA_MATCH) {
                throw new DashboardFailure(
                    DashboardFailureCode.VALIDATION_ERROR,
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

    private static boolean offers(Resolution resolution, UUID device, String metric, String unit) {
        return resolution
            .choices()
            .stream()
            .anyMatch(
                choice ->
                    choice.deviceId().equals(device) &&
                    choice.family().widgetKind() == WidgetDataKind.REGISTERED_NUMERIC_METRIC &&
                    Objects.equals(metric, choice.key()) &&
                    Objects.equals(unit, choice.unit())
            );
    }
}
