package com.voltcanary.dashboard.templates;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.dashboard.application.DashboardCapabilityResolution;
import com.voltcanary.dashboard.application.DashboardCapabilityResolution.DataSelection;
import com.voltcanary.dashboard.contract.QueryTypes.IncidentMode;
import com.voltcanary.dashboard.contract.QueryTypes.Manifest;
import com.voltcanary.dashboard.contract.QueryTypes.Reducer;
import com.voltcanary.dashboard.domain.CapabilityPeriod;
import com.voltcanary.dashboard.domain.DashboardDataChoices.Resolution;
import com.voltcanary.dashboard.domain.DashboardDefinition;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.DeviceTypeCodes;
import com.voltcanary.dashboard.domain.VisualizationCompatibility;
import com.voltcanary.dashboard.domain.WidgetLimits;
import com.voltcanary.dashboard.domain.WidgetType;
import com.voltcanary.dashboard.i18n.DashboardMessages;
import com.voltcanary.dashboard.port.TemplateDeviceCatalogue;
import com.voltcanary.dashboard.query.WidgetManifests;
import com.voltcanary.dashboard.templates.DashboardCompositionPreparation.Panel;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Turns one widget choice into a stored widget, or into the question that the user must answer. */
@Component
@RequiredArgsConstructor
public class CompositionPanelCompiler {

    private static final int WIDGET_TYPE_VERSION = 1;
    private static final int SINGLE_DEVICE = 1;
    private static final int SINGLE_SOURCE = 1;
    private static final Pattern WIDGET_KEY = Pattern.compile("[A-Za-z][A-Za-z0-9_-]{0,59}");
    private static final Pattern VEHICLE_FIELD = Pattern.compile("[A-Za-z][A-Za-z0-9_.]{0,99}");
    private static final String VARIABLE_METRIC_PREFIX = "var_";

    private final WidgetManifests manifests;
    private final DashboardCapabilityResolution capabilities;
    private final ObjectMapper mapper;

    /** The authorized equipment of the whole composition and what is known about its data. */
    record Selection(
        List<UUID> deviceIds,
        CapabilityPeriod period,
        Map<UUID, TemplateDeviceCatalogue.Device> devices,
        Resolution data
    ) {}

    /** Either a widget or a question. */
    record Compiled(DashboardDefinition.Widget widget, String question) {}

    private record Draft(
        Panel panel,
        WidgetType type,
        List<UUID> ids,
        CapabilityPeriod period,
        ObjectNode query,
        ObjectNode presentation
    ) {}

    Compiled compile(Panel panel, Selection selection) {
        requireWellFormed(panel);
        List<UUID> ids = panel.deviceIds() == null ? selection.deviceIds() : panel.deviceIds();
        requireSelected(ids, selection);
        var period =
            panel.period() == null
                ? Optional.of(selection.period())
                : CapabilityPeriod.named(panel.period());
        if (period.isEmpty()) {
            return new Compiled(
                null,
                panel.title() + DashboardMessages.SELECT_A_SUPPORTED_PERIOD.text()
            );
        }
        var draft = new Draft(
            panel,
            WidgetType.of(panel.type()),
            ids,
            period.get(),
            mapper.createObjectNode(),
            mapper.createObjectNode()
        );
        draft.query().set("time", new DefinitionParts(mapper).time(period.get()));
        Optional<String> question = appearance(draft);
        if (question.isEmpty()) {
            requireCompatibleData(draft, selection);
            question = measurement(draft, selection);
        }
        if (question.isEmpty()) {
            question = position(draft, selection);
        }
        if (question.isPresent()) {
            return new Compiled(null, question.get());
        }
        ObjectNode payload = note(draft);
        if (draft.type() == WidgetType.INCIDENT_LIST) {
            draft.query().put("incidentMode", IncidentMode.ACTIVE.name());
        }
        if (panel.settings() != null) {
            new PanelPresentation(mapper).settings(panel, draft.presentation());
        }
        return new Compiled(
            new DashboardDefinition.Widget(
                panel.key(),
                panel.type(),
                WIDGET_TYPE_VERSION,
                panel.title(),
                new DefinitionParts(mapper).scope(ids),
                draft.query(),
                draft.presentation(),
                mapper.createObjectNode(),
                payload
            ),
            null
        );
    }

    private void requireWellFormed(Panel panel) {
        if (
            !WIDGET_KEY.matcher(panel.key()).matches() ||
            panel.type() == null ||
            manifests
                .find(panel.type(), WIDGET_TYPE_VERSION)
                .filter(Manifest::supported)
                .isEmpty() ||
            panel.title() == null ||
            panel.title().isBlank() ||
            panel.title().length() > WidgetLimits.MAX_TITLE_CHARACTERS ||
            (panel.width() != null && PanelWidth.named(panel.width()).isEmpty()) ||
            (panel.height() != null &&
                (panel.height() < DashboardTemplateLayout.MIN_PANEL_ROWS ||
                    panel.height() > DashboardTemplateLayout.MAX_PANEL_ROWS))
        ) {
            throw invalid("Invalid widget type, key, title or size");
        }
    }

    private static void requireSelected(List<UUID> ids, Selection selection) {
        if (
            ids.isEmpty() ||
            ids.stream().anyMatch(Objects::isNull) ||
            Set.copyOf(ids).size() != ids.size() ||
            !selection.devices().keySet().containsAll(ids)
        ) {
            throw new DashboardFailure(
                DashboardFailureCode.NO_ACCESS,
                "Widget selection must belong to the authorized composition"
            );
        }
    }

    private Optional<String> appearance(Draft draft) {
        Panel panel = draft.panel();
        new PanelPresentation(mapper).header(panel, draft.type(), draft.presentation());
        if (panel.visualization() == null) {
            return Optional.empty();
        }
        if (!VisualizationCompatibility.choices(panel.type()).contains(panel.visualization())) {
            return Optional.of(
                panel.title() +
                    DashboardMessages.THIS_PRESENTATION_IS_INCOMPATIBLE_WITH_THE_WIDGET.text()
            );
        }
        draft.presentation().put("visualization", panel.visualization());
        return Optional.empty();
    }

    private void requireCompatibleData(Draft draft, Selection selection) {
        Panel panel = draft.panel();
        capabilities.requireCompatible(
            selection.data(),
            draft.ids(),
            DataSelection.builder()
                .widgetType(panel.type())
                .source(panel.sourceId())
                .metric(panel.metric())
                .unit(panel.unit())
                .field(panel.vehicleField())
                .visualization(panel.visualization())
                .expectedChoiceId(panel.dataChoiceId())
                .build()
        );
    }

    private Optional<String> measurement(Draft draft, Selection selection) {
        Panel panel = draft.panel();
        if (!draft.type().showsRegisteredMetric()) {
            return panel.metric() != null || panel.unit() != null || panel.reducer() != null
                ? Optional.of(
                      panel.title() +
                          DashboardMessages.MEASUREMENT_PARAMETERS_ARE_INCOMPATIBLE_WITH_THIS_WIDGET.text()
                  )
                : Optional.empty();
        }
        if (
            panel.metric() == null ||
            panel.unit() == null ||
            panel.metric().startsWith(VARIABLE_METRIC_PREFIX)
        ) {
            return Optional.of(
                panel.title() +
                    DashboardMessages.SELECT_A_REGISTERED_METRIC_AND_UNIT_SOURCE_BOUND_VARIABLES.text()
            );
        }
        if (draft.type() == WidgetType.LATEST_VALUE && draft.ids().size() != SINGLE_DEVICE) {
            return Optional.of(
                panel.title() + DashboardMessages.SELECT_ONE_DEVICE_FOR_THE_CURRENT_VALUE.text()
            );
        }
        var silent = withoutMetric(draft, selection);
        if (silent.isPresent()) {
            return Optional.of(
                silent.get().name() +
                    DashboardMessages.METRIC.text() +
                    panel.metric() +
                    " (" +
                    panel.unit() +
                    DashboardMessages.UNAVAILABLE_SELECT_A_REGISTERED_METRIC.text()
            );
        }
        draft
            .query()
            .put("metric", panel.metric())
            .put("unit", panel.unit())
            .put("reducer", reducer(draft));
        if (draft.type() == WidgetType.TIME_SERIES) {
            draft.query().set(
                "series",
                mapper.valueToTree(
                    draft
                        .ids()
                        .stream()
                        .map(id -> Map.of("deviceId", id, "metric", panel.metric()))
                        .toList()
                )
            );
        }
        return Optional.empty();
    }

    /** One observed series fixes the metric. A device without any reading joins it later. */
    private static Optional<TemplateDeviceCatalogue.Device> withoutMetric(
        Draft draft,
        Selection selection
    ) {
        String metric = draft.panel().metric();
        String unit = draft.panel().unit();
        var devices = draft.ids().stream().map(selection.devices()::get).toList();
        boolean observed = devices.stream().anyMatch(device -> device.offers(metric, unit));
        return devices
            .stream()
            .filter(
                device -> !device.offers(metric, unit) && !(observed && device.metrics().isEmpty())
            )
            .findFirst();
    }

    private Optional<String> position(Draft draft, Selection selection) {
        Panel panel = draft.panel();
        if (!draft.type().showsPositions()) {
            return panel.sourceId() == null
                ? Optional.empty()
                : Optional.of(
                      panel.title() +
                          DashboardMessages.SEPARATE_SOURCE_SELECTION_IS_SUPPORTED_FOR_MAPS_USE_THE.text()
                  );
        }
        if (
            draft.type() != WidgetType.VEHICLE_MAP &&
            (draft.ids().size() != SINGLE_DEVICE ||
                panel.vehicleField() == null ||
                !VEHICLE_FIELD.matcher(panel.vehicleField()).matches())
        ) {
            return Optional.of(
                panel.title() + DashboardMessages.SELECT_ONE_VEHICLE_AND_SOURCE_FIELD.text()
            );
        }
        if (!draft.period().sourceHistorySupported()) {
            return Optional.of(DashboardMessages.FOR_MAPS_SELECT_A_PERIOD_UP_TO_24_HOURS.text());
        }
        var sources = new LinkedHashMap<String, String>();
        for (UUID id : draft.ids()) {
            var device = selection.devices().get(id);
            if (!device.type().equals(DeviceTypeCodes.VEHICLE)) {
                return Optional.of(
                    device.name() + DashboardMessages.MOVEMENT_MAPS_REQUIRE_A_VEHICLE.text()
                );
            }
            var available = device
                .sources()
                .stream()
                .filter(source -> panel.sourceId() == null || panel.sourceId().equals(source.id()))
                .toList();
            if (available.size() != SINGLE_SOURCE) {
                return Optional.of(
                    device.name() + DashboardMessages.SELECT_ONE_REGISTERED_COORDINATE_SOURCE.text()
                );
            }
            sources.put(id.toString(), available.getFirst().sourceId());
        }
        if (draft.ids().size() == SINGLE_DEVICE) {
            draft.query().put("sourceId", sources.values().iterator().next());
        } else {
            draft.query().set("vehicleSources", mapper.valueToTree(sources));
        }
        new PanelPresentation(mapper).position(panel, draft.presentation());
        return Optional.empty();
    }

    private ObjectNode note(Draft draft) {
        String text = draft.panel().text();
        boolean note = draft.type() == WidgetType.CONTEXT_NOTE;
        if (text != null && (!note || text.length() > WidgetLimits.MAX_NOTE_CHARACTERS)) {
            throw invalid("Only a note may contain bounded text");
        }
        ObjectNode payload = mapper.createObjectNode();
        return note ? payload.put("text", text == null ? "" : text) : payload;
    }

    private static String reducer(Draft draft) {
        if (draft.panel().reducer() != null) {
            return draft.panel().reducer();
        }
        return (draft.type() == WidgetType.METRIC_SUMMARY ? Reducer.MEAN : Reducer.RAW).name();
    }

    static DashboardFailure invalid(String message) {
        return new DashboardFailure(DashboardFailureCode.VALIDATION_ERROR, message, "widgets");
    }
}
