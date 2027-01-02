package com.voltcanary.dashboard.templates;

import com.voltcanary.dashboard.domain.CapabilityPeriod;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardDefinition;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.DeviceTypeCodes;
import com.voltcanary.dashboard.domain.WidgetType;
import com.voltcanary.dashboard.i18n.DashboardMessages;
import com.voltcanary.dashboard.port.DashboardOwnership;
import com.voltcanary.dashboard.port.TemplateDeviceCatalogue;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Authoritative bounded materialization; shared template data and normal validators own semantics. */
@Service
@RequiredArgsConstructor
public class DashboardTemplatePreparation {

    public record Request(
        int version,
        String name,
        List<UUID> deviceIds,
        String period,
        List<String> metricKeys,
        List<UUID> sourceIds,
        List<DashboardTemplateLayout.Panel> panelLayout
    ) {
        public Request(
            int version,
            String name,
            List<UUID> deviceIds,
            String period,
            List<String> metricKeys,
            List<UUID> sourceIds
        ) {
            this(version, name, deviceIds, period, metricKeys, sourceIds, null);
        }
    }

    public record Prepared(
        PreparationStatus status,
        String templateId,
        int templateVersion,
        String digest,
        DashboardDefinition definition,
        List<String> diagnostics,
        List<Map<String, Object>> devices
    ) {}

    private static final int MAX_NAME_CHARACTERS = 80;
    private static final int MAX_DEVICES = 20;
    private static final int MAX_METRIC_KEYS = 100;
    private static final int UNAMBIGUOUS_SOURCE = 1;
    /** Widgets that need meters, tariffs or facts which only the owner can confirm. */
    private static final Set<WidgetType> CONFIRMED_INPUTS = EnumSet.of(
        WidgetType.ENERGY_PERIOD,
        WidgetType.ESTIMATED_COST,
        WidgetType.PEAK_AND_RANKING,
        WidgetType.UPTIME_OR_CYCLE
    );

    private final DashboardTaskTemplates templates;
    private final DashboardOwnership ownership;
    private final TemplateDeviceCatalogue catalogue;
    private final TemplateDefinitionChecks checks;
    private final DashboardTemplateAssembler assembler;

    public Prepared prepare(
        DashboardActor actor,
        String authorization,
        String templateId,
        Request request
    ) {
        var template = templates
            .catalog()
            .stream()
            .filter(item -> item.id().equals(templateId))
            .findFirst()
            .orElseThrow(() ->
                new DashboardFailure(DashboardFailureCode.NOT_FOUND, "Template is unavailable")
            );
        requireBounded(request);
        if (!template.available() || template.version() != request.version()) {
            return question(
                template,
                List.of(
                    DashboardMessages.THE_TEMPLATE_VERSION_CHANGED_OR_IS_UNAVAILABLE_PREPARE_A.text()
                )
            );
        }
        var panels = new DashboardTemplateLayout().select(template, request.panelLayout());
        var period = CapabilityPeriod.named(
            request.period() == null ? template.period() : request.period()
        );
        if (period.isEmpty()) {
            return question(
                template,
                List.of(DashboardMessages.SELECT_A_SUPPORTED_RELATIVE_PERIOD.text())
            );
        }
        var devices = authorizedDevices(actor, authorization, request.deviceIds());
        List<String> issues = issues(template, panels, devices, request);
        if (!issues.isEmpty()) {
            return question(template, List.copyOf(issues));
        }
        DashboardDefinition definition = assembler.assemble(
            template,
            request.name(),
            period.get(),
            devices,
            metricKeys(request),
            request.panelLayout()
        );
        checks.validate(actor, authorization, definition);
        return new Prepared(
            PreparationStatus.READY,
            template.id(),
            template.version(),
            assembler.templateDigest(definition),
            definition,
            List.of(
                DashboardMessages.PRIVATE_DRAFT_PUBLICATION_PERMISSIONS_AND_THE_DEFAULT_DASHBOARD_WILL.text()
            ),
            DefinitionParts.labels(devices)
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
            (request.metricKeys() != null &&
                (request.metricKeys().size() > MAX_METRIC_KEYS ||
                    request.metricKeys().stream().anyMatch(Objects::isNull))) ||
            (request.sourceIds() != null &&
                (request.sourceIds().size() > MAX_DEVICES ||
                    request.sourceIds().stream().anyMatch(Objects::isNull)))
        ) {
            throw new DashboardFailure(
                DashboardFailureCode.LIMIT_EXCEEDED,
                "Choose a name and 1–" + MAX_DEVICES + " distinct personal devices"
            );
        }
    }

    /** Checks the complete selection before any resource label is fetched or disclosed. */
    private List<TemplateDeviceCatalogue.Device> authorizedDevices(
        DashboardActor actor,
        String authorization,
        List<UUID> deviceIds
    ) {
        var selected = Set.copyOf(deviceIds);
        if (!ownership.readableDevices(authorization, selected, actor).containsAll(selected)) {
            throw new DashboardFailure(
                DashboardFailureCode.NO_ACCESS,
                "Template binding is unavailable"
            );
        }
        return deviceIds
            .stream()
            .map(id -> catalogue.read(authorization, id))
            .toList();
    }

    private static Set<String> metricKeys(Request request) {
        return request.metricKeys() == null ? Set.of() : Set.copyOf(request.metricKeys());
    }

    /** Everything that the user must change before the template fits the selected equipment. */
    private static List<String> issues(
        DashboardTaskTemplates.Template template,
        List<DashboardTaskTemplates.Panel> panels,
        List<TemplateDeviceCatalogue.Device> devices,
        Request request
    ) {
        List<String> issues = new ArrayList<>();
        if (
            TaskTemplateId.REFRIGERATION.is(template) &&
            devices.stream().anyMatch(device -> !device.type().equals(DeviceTypeCodes.FRIDGE))
        ) {
            issues.add(
                DashboardMessages.THE_REFRIGERATION_TEMPLATE_REQUIRES_FRIDGES_SELECT_COMPATIBLE_DEVICES.text()
            );
        }
        if (
            panels
                .stream()
                .anyMatch(panel -> CONFIRMED_INPUTS.contains(WidgetType.of(panel.type())))
        ) {
            issues.add(
                DashboardMessages.FOR_THIS_TEMPLATE_CONFIRM_PHYSICAL_METERS_TARIFFS_OR_PRODUCTION.text()
            );
        }
        Set<String> expectedMetrics = panels
            .stream()
            .map(DashboardTaskTemplates.Panel::metric)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
        issues.addAll(metricSelectionIssues(expectedMetrics, request));
        requireOwnSources(devices, request);
        if (
            !expectedMetrics.isEmpty() &&
            devices.stream().anyMatch(device -> device.sources().size() != UNAMBIGUOUS_SOURCE)
        ) {
            issues.add(
                DashboardMessages.FOR_STANDARD_MEASUREMENT_PANELS_SELECT_EQUIPMENT_WITH_ONE_UNAMBIGUOUS.text()
            );
        }
        issues.addAll(missingMetrics(template, panels, devices, metricKeys(request)));
        return issues;
    }

    private static List<String> metricSelectionIssues(Set<String> expected, Request request) {
        List<String> issues = new ArrayList<>();
        Set<String> chosen = metricKeys(request);
        if (!expected.containsAll(chosen)) {
            issues.add(
                DashboardMessages.THE_METRIC_DOES_NOT_BELONG_TO_THE_SELECTED_TEMPLATE.text()
            );
        }
        if (request.panelLayout() != null && !chosen.isEmpty() && !chosen.containsAll(expected)) {
            issues.add(
                DashboardMessages.SELECTED_PANELS_AND_METRICS_DIFFER_SPECIFY_THE_PANELS_PANELS.text()
            );
        }
        return issues;
    }

    private static void requireOwnSources(
        List<TemplateDeviceCatalogue.Device> devices,
        Request request
    ) {
        var sources = devices
            .stream()
            .flatMap(device -> device.sources().stream())
            .map(TemplateDeviceCatalogue.Source::id)
            .collect(Collectors.toSet());
        if (request.sourceIds() != null && !sources.containsAll(request.sourceIds())) {
            throw new DashboardFailure(
                DashboardFailureCode.NO_ACCESS,
                "Source selection is unavailable"
            );
        }
    }

    private static List<String> missingMetrics(
        DashboardTaskTemplates.Template template,
        List<DashboardTaskTemplates.Panel> panels,
        List<TemplateDeviceCatalogue.Device> devices,
        Set<String> metricKeys
    ) {
        List<String> issues = new ArrayList<>();
        for (var panel : panels) {
            if (panel.metric() == null || !DashboardTemplateAssembler.selected(panel, metricKeys)) {
                continue;
            }
            for (var device : DashboardTemplateAssembler.measured(template, panel, devices)) {
                if (!device.offers(panel.metric(), panel.unit())) {
                    issues.add(
                        device.name() +
                            DashboardMessages.UNAVAILABLE_METRIC.text() +
                            panel.metric() +
                            " (" +
                            panel.unit() +
                            DashboardMessages.SELECT_COMPATIBLE_EQUIPMENT.text()
                    );
                }
            }
        }
        return issues;
    }

    private static Prepared question(
        DashboardTaskTemplates.Template template,
        List<String> messages
    ) {
        return new Prepared(
            PreparationStatus.NEEDS_INPUT,
            template.id(),
            template.version(),
            null,
            null,
            messages,
            List.of()
        );
    }
}
