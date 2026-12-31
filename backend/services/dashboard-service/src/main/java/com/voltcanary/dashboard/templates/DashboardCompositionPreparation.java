package com.voltcanary.dashboard.templates;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.dashboard.application.DashboardCapabilityResolution;
import com.voltcanary.dashboard.domain.CapabilityPeriod;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardDefinition;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.i18n.DashboardMessages;
import com.voltcanary.dashboard.port.DashboardOwnership;
import com.voltcanary.dashboard.port.TemplateDeviceCatalogue;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Compiles bounded widget choices through the same contracts as the ordinary editor. */
@Service
@RequiredArgsConstructor
public class DashboardCompositionPreparation {

    @Builder
    public record Panel(
        String key,
        String type,
        String title,
        List<UUID> deviceIds,
        String metric,
        String unit,
        UUID sourceId,
        String visualization,
        String reducer,
        String text,
        String width,
        Integer height,
        String period,
        Boolean showTitle,
        Boolean showMapDetails,
        String vehicleField,
        Boolean compact,
        Boolean showMapNotices,
        Map<String, Object> settings,
        String dataChoiceId
    ) {}

    public record Request(String name, String period, List<UUID> deviceIds, List<Panel> widgets) {}

    public record Prepared(
        PreparationStatus status,
        String digest,
        DashboardDefinition definition,
        List<String> diagnostics,
        List<Map<String, Object>> devices
    ) {}

    private static final int MAX_NAME_CHARACTERS = 80;
    private static final int MAX_DEVICES = 20;
    private static final int DEFINITION_VERSION = 1;
    private static final CapabilityPeriod DEFAULT_PERIOD = CapabilityPeriod.LAST_24_HOURS;

    private final DashboardOwnership ownership;
    private final TemplateDeviceCatalogue catalogue;
    private final TemplateDefinitionChecks checks;
    private final DashboardTemplateAssembler digests;
    private final ObjectMapper mapper;
    private final DashboardCapabilityResolution capabilities;
    private final CompositionPanelCompiler panels;

    public Prepared prepare(DashboardActor actor, String authorization, Request request) {
        requireBounded(request);
        var period =
            request.period() == null
                ? Optional.of(DEFAULT_PERIOD)
                : CapabilityPeriod.named(request.period());
        if (period.isEmpty()) {
            return question(DashboardMessages.SELECT_A_SUPPORTED_RELATIVE_PERIOD.text());
        }
        Map<UUID, TemplateDeviceCatalogue.Device> devices = authorizedDevices(
            actor,
            authorization,
            request.deviceIds()
        );
        var selection = new CompositionPanelCompiler.Selection(
            request.deviceIds(),
            period.get(),
            devices,
            capabilities.resolve(
                actor,
                authorization,
                new DashboardCapabilityResolution.Request(
                    request.deviceIds(),
                    CapabilityPeriod.LAST_1_HOUR,
                    null
                )
            )
        );
        List<DashboardDefinition.Widget> widgets = new ArrayList<>();
        var keys = new HashSet<String>();
        for (Panel panel : request.widgets()) {
            if (panel == null || panel.key() == null || !keys.add(panel.key())) {
                throw CompositionPanelCompiler.invalid("Invalid widget type, key, title or size");
            }
            var compiled = panels.compile(panel, selection);
            if (compiled.question() != null) {
                return question(compiled.question());
            }
            widgets.add(compiled.widget());
        }
        var parts = new DefinitionParts(mapper);
        DashboardDefinition definition = new DashboardDefinition(
            DEFINITION_VERSION,
            request.name().trim(),
            "",
            parts.context(request.deviceIds(), period.get()),
            List.of(),
            List.copyOf(widgets),
            parts.layouts(
                request
                    .widgets()
                    .stream()
                    .map(panel ->
                        new DashboardTemplateLayout.Panel(
                            panel.key(),
                            panel.width(),
                            panel.height()
                        )
                    )
                    .toList()
            )
        );
        checks.validate(actor, authorization, definition);
        return new Prepared(
            PreparationStatus.READY,
            digests.digest(definition),
            definition,
            List.of(),
            DefinitionParts.labels(devices.values())
        );
    }

    private static void requireBounded(Request request) {
        if (
            request == null ||
            request.name() == null ||
            request.name().isBlank() ||
            request.name().length() > MAX_NAME_CHARACTERS ||
            request.deviceIds() == null ||
            request.deviceIds().isEmpty() ||
            request.deviceIds().size() > MAX_DEVICES ||
            request.deviceIds().stream().anyMatch(Objects::isNull) ||
            Set.copyOf(request.deviceIds()).size() != request.deviceIds().size() ||
            request.widgets() == null ||
            request.widgets().isEmpty() ||
            request.widgets().size() > DashboardTemplateLayout.MAX_PANELS
        ) {
            throw CompositionPanelCompiler.invalid(
                "Choose a name, 1–" +
                    MAX_DEVICES +
                    " devices and 1–" +
                    DashboardTemplateLayout.MAX_PANELS +
                    " widgets"
            );
        }
    }

    /** Authorizes the whole selection before any label or measurement is retrieved. */
    private Map<UUID, TemplateDeviceCatalogue.Device> authorizedDevices(
        DashboardActor actor,
        String authorization,
        List<UUID> deviceIds
    ) {
        var selected = Set.copyOf(deviceIds);
        if (!ownership.readableDevices(authorization, selected, actor).containsAll(selected)) {
            throw new DashboardFailure(
                DashboardFailureCode.NO_ACCESS,
                "Composition binding is unavailable"
            );
        }
        Map<UUID, TemplateDeviceCatalogue.Device> devices = new LinkedHashMap<>();
        for (UUID id : deviceIds) {
            devices.put(id, catalogue.read(authorization, id));
        }
        return devices;
    }

    private static Prepared question(String message) {
        return new Prepared(PreparationStatus.NEEDS_INPUT, null, null, List.of(message), List.of());
    }
}
