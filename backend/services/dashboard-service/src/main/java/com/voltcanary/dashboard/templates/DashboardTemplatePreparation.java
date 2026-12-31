package com.voltcanary.dashboard.templates;

import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardDefinition;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.DeviceTypeCodes;
import com.voltcanary.dashboard.i18n.DashboardMessages;
import com.voltcanary.dashboard.port.DashboardOwnership;
import com.voltcanary.dashboard.port.TemplateDeviceCatalogue;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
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
        if (
            request == null ||
            request.name() == null ||
            request.name().isBlank() ||
            request.name().length() > 80 ||
            request.deviceIds() == null ||
            request.deviceIds().isEmpty() ||
            request.deviceIds().size() > 20 ||
            request.deviceIds().stream().anyMatch(java.util.Objects::isNull) ||
            Set.copyOf(request.deviceIds()).size() != request.deviceIds().size() ||
            (request.metricKeys() != null &&
                (request.metricKeys().size() > 100 ||
                    request.metricKeys().stream().anyMatch(java.util.Objects::isNull))) ||
            (request.sourceIds() != null &&
                (request.sourceIds().size() > 20 ||
                    request.sourceIds().stream().anyMatch(java.util.Objects::isNull)))
        ) {
            throw new DashboardFailure(
                DashboardFailureCode.LIMIT_EXCEEDED,
                "Choose a name and 1–20 distinct personal devices"
            );
        }
        if (!template.available() || template.version() != request.version()) return question(
            template,
            DashboardMessages.THE_TEMPLATE_VERSION_CHANGED_OR_IS_UNAVAILABLE_PREPARE_A.text()
        );
        var panels = new DashboardTemplateLayout().select(template, request.panelLayout());
        String period = request.period() == null ? template.period() : request.period();
        if (
            !Set.of(
                "LAST_1_HOUR",
                "LAST_6_HOURS",
                "LAST_24_HOURS",
                "LAST_7_DAYS",
                "LAST_30_DAYS"
            ).contains(period)
        ) {
            return question(template, DashboardMessages.SELECT_A_SUPPORTED_RELATIVE_PERIOD.text());
        }
        // Check the complete selection before fetching/disclosing any resource labels.
        for (UUID id : request.deviceIds())
            if (!ownership.canReadDevice(authorization, id, actor)) {
                throw new DashboardFailure(
                    DashboardFailureCode.NO_ACCESS,
                    "Template binding is unavailable"
                );
            }
        List<TemplateDeviceCatalogue.Device> devices = request
            .deviceIds()
            .stream()
            .map(id -> catalogue.read(authorization, id))
            .toList();
        List<String> issues = new ArrayList<>();
        if (
            template.id().equals("refrigeration") &&
            devices.stream().anyMatch(device -> !device.type().equals(DeviceTypeCodes.FRIDGE))
        ) {
            issues.add(
                DashboardMessages.THE_REFRIGERATION_TEMPLATE_REQUIRES_FRIDGES_SELECT_COMPATIBLE_DEVICES.text()
            );
        }
        if (
            panels
                .stream()
                .anyMatch(panel ->
                    Set.of(
                        "energy-period",
                        "estimated-cost",
                        "peak-and-ranking",
                        "uptime-or-cycle"
                    ).contains(panel.type())
                )
        ) {
            issues.add(
                DashboardMessages.FOR_THIS_TEMPLATE_CONFIRM_PHYSICAL_METERS_TARIFFS_OR_PRODUCTION.text()
            );
        }
        Set<String> expectedMetrics = panels
            .stream()
            .map(DashboardTaskTemplates.Panel::metric)
            .filter(java.util.Objects::nonNull)
            .collect(java.util.stream.Collectors.toSet());
        if (
            request.metricKeys() != null && !expectedMetrics.containsAll(request.metricKeys())
        ) issues.add(DashboardMessages.THE_METRIC_DOES_NOT_BELONG_TO_THE_SELECTED_TEMPLATE.text());
        if (
            request.panelLayout() != null &&
            request.metricKeys() != null &&
            !request.metricKeys().isEmpty() &&
            !request.metricKeys().containsAll(expectedMetrics)
        ) issues.add(
            DashboardMessages.SELECTED_PANELS_AND_METRICS_DIFFER_SPECIFY_THE_PANELS_PANELS.text()
        );
        var sources = devices
            .stream()
            .flatMap(device -> device.sources().stream())
            .map(TemplateDeviceCatalogue.Source::id)
            .collect(java.util.stream.Collectors.toSet());
        if (
            request.sourceIds() != null && !sources.containsAll(request.sourceIds())
        ) throw new DashboardFailure(
            DashboardFailureCode.NO_ACCESS,
            "Source selection is unavailable"
        );
        if (
            !expectedMetrics.isEmpty() &&
            devices.stream().anyMatch(device -> device.sources().size() != 1)
        ) {
            issues.add(
                DashboardMessages.FOR_STANDARD_MEASUREMENT_PANELS_SELECT_EQUIPMENT_WITH_ONE_UNAMBIGUOUS.text()
            );
        }
        for (var panel : panels) {
            if (panel.metric() == null) continue;
            if (
                request.metricKeys() != null &&
                !request.metricKeys().isEmpty() &&
                !request.metricKeys().contains(panel.metric())
            ) continue;
            List<TemplateDeviceCatalogue.Device> measured =
                template.id().equals("my-devices") && panel.type().equals("latest-value")
                    ? devices
                    : List.of(devices.getFirst());
            for (var device : measured)
                if (
                    device
                        .metrics()
                        .stream()
                        .noneMatch(
                            metric ->
                                metric.name().equals(panel.metric()) &&
                                metric.unit().equals(panel.unit())
                        )
                ) {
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
        if (!issues.isEmpty()) return new Prepared(
            PreparationStatus.NEEDS_INPUT,
            template.id(),
            template.version(),
            null,
            null,
            List.copyOf(issues),
            List.of()
        );
        DashboardDefinition definition = assembler.assemble(
            template,
            request.name(),
            period,
            devices,
            request.metricKeys() == null ? Set.of() : Set.copyOf(request.metricKeys()),
            request.panelLayout()
        );
        checks.validate(actor, authorization, definition);
        List<Map<String, Object>> labels = devices
            .stream()
            .map(device ->
                Map.<String, Object>of(
                    "id",
                    device.id(),
                    "name",
                    device.name(),
                    "type",
                    device.type(),
                    "sourceIds",
                    device.sources().stream().map(TemplateDeviceCatalogue.Source::id).toList()
                )
            )
            .toList();
        return new Prepared(
            PreparationStatus.READY,
            template.id(),
            template.version(),
            assembler.digest(definition),
            definition,
            List.of(
                DashboardMessages.PRIVATE_DRAFT_PUBLICATION_PERMISSIONS_AND_THE_DEFAULT_DASHBOARD_WILL.text()
            ),
            labels
        );
    }

    private Prepared question(DashboardTaskTemplates.Template template, String message) {
        return new Prepared(
            PreparationStatus.NEEDS_INPUT,
            template.id(),
            template.version(),
            null,
            null,
            List.of(message),
            List.of()
        );
    }
}
