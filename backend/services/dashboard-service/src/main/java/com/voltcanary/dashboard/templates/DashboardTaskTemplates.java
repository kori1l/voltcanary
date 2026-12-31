package com.voltcanary.dashboard.templates;

import com.voltcanary.dashboard.contract.QueryTypes.CompareMode;
import com.voltcanary.dashboard.domain.CapabilityPeriod;
import com.voltcanary.dashboard.domain.WidgetType;
import com.voltcanary.dashboard.query.WidgetManifests;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Immutable task defaults. Resource slots contain symbols, never tenant IDs. */
@Component
@RequiredArgsConstructor
public class DashboardTaskTemplates {

    public record Panel(
        String key,
        String type,
        String title,
        String slot,
        String metric,
        String unit,
        Map<String, Object> query,
        String drillDown
    ) {}

    public record Template(
        String id,
        int version,
        String title,
        String task,
        String persona,
        List<String> segments,
        boolean available,
        String explanation,
        String period,
        int seriesHours,
        List<String> slots,
        List<Panel> panels
    ) {}

    private static final int TEMPLATE_VERSION = 1;
    private static final int WIDGET_MANIFEST_VERSION = 1;
    private static final int HOURS_PER_DAY = 24;
    private static final int SHIFT_HOURS = 6;

    private final WidgetManifests manifests;

    public List<Template> catalog() {
        return List.of(
            shift(),
            myDevices(),
            refrigeration(),
            technician(),
            energy(),
            workspaceMatrix(),
            authorizedCohort(),
            confirmedProduction()
        );
    }

    private Template shift() {
        return template(
            TaskTemplateId.SHIFT,
            "Shift overview",
            "Start a shift and review current incidents",
            TemplatePersona.MANAGER,
            List.of("Café", "Store", "Laundry", "Property"),
            CapabilityPeriod.LAST_24_HOURS,
            SHIFT_HOURS,
            List.of(
                TemplatePanels.count(),
                TemplatePanels.incidents(),
                TemplatePanels.maintenance(),
                TemplatePanels.power(),
                TemplatePanels.quality()
            )
        );
    }

    private Template myDevices() {
        return template(
            TaskTemplateId.MY_DEVICES,
            "My devices",
            "Check measurements and recorded problems",
            TemplatePersona.OWNER,
            List.of("Home", "Workshop", "IT"),
            CapabilityPeriod.LAST_24_HOURS,
            HOURS_PER_DAY,
            List.of(
                TemplatePanels.latest("power", "Latest power", "activePowerW", "W"),
                TemplatePanels.incidents(),
                TemplatePanels.power(),
                TemplatePanels.quality()
            )
        );
    }

    private Template refrigeration() {
        return template(
            TaskTemplateId.REFRIGERATION,
            "Refrigeration",
            "Review recorded temperature and power separately",
            TemplatePersona.MANAGER,
            List.of("Café", "Store", "Home"),
            CapabilityPeriod.LAST_24_HOURS,
            HOURS_PER_DAY,
            List.of(
                TemplatePanels.latest("temperature", "Latest temperature", "temperatureC", "C"),
                TemplatePanels.panel(
                    "temperature-series",
                    WidgetType.TIME_SERIES,
                    "Temperature history",
                    TemplateSlot.PRIMARY,
                    "temperatureC",
                    "C",
                    Map.of(),
                    "/devices"
                ),
                TemplatePanels.power(),
                TemplatePanels.incidents(),
                TemplatePanels.risk(),
                TemplatePanels.maintenance()
            )
        );
    }

    private Template technician() {
        return template(
            TaskTemplateId.TECHNICIAN,
            "Technician",
            "Review recorded risk, incidents and upcoming maintenance",
            TemplatePersona.TECHNICIAN,
            List.of("Service", "Property", "Workshop", "IT"),
            CapabilityPeriod.LAST_24_HOURS,
            HOURS_PER_DAY,
            List.of(
                TemplatePanels.risk(),
                TemplatePanels.incidents(),
                TemplatePanels.maintenance(),
                TemplatePanels.quality(),
                TemplatePanels.panel(
                    "note",
                    WidgetType.CONTEXT_NOTE,
                    "Task context",
                    null,
                    null,
                    null,
                    Map.of(),
                    "/devices"
                )
            )
        );
    }

    private Template energy() {
        return new Template(
            TaskTemplateId.ENERGY.wireValue(),
            TEMPLATE_VERSION,
            "Energy",
            "Compare verified energy periods",
            TemplatePersona.OWNER.title(),
            List.of("Café", "Store", "Laundry", "Property", "Workshop", "IT", "Service", "Home"),
            manifests
                .find(WidgetType.ENERGY_PERIOD.wireValue(), WIDGET_MANIFEST_VERSION)
                .map(item -> item.supported())
                .orElse(false),
            "Uses saved physical meters, covered energy and recorded equipment peaks. Tariff cost and confirmed cycles are separate capabilities.",
            CapabilityPeriod.LAST_7_DAYS.name(),
            HOURS_PER_DAY,
            slots(TemplateSlot.PRIMARY, TemplateSlot.EQUIPMENT),
            List.of(
                TemplatePanels.panel(
                    "energy",
                    WidgetType.ENERGY_PERIOD,
                    "Covered energy consumption",
                    TemplateSlot.EQUIPMENT,
                    null,
                    null,
                    Map.of("compare", Map.of("mode", CompareMode.PREVIOUS.name())),
                    "/devices"
                ),
                TemplatePanels.panel(
                    "peak",
                    WidgetType.PEAK_AND_RANKING,
                    "Recorded peak and ranking",
                    TemplateSlot.EQUIPMENT,
                    null,
                    null,
                    Map.of(),
                    "/devices"
                ),
                TemplatePanels.panel(
                    "cost",
                    WidgetType.ESTIMATED_COST,
                    "Estimated energy cost",
                    TemplateSlot.EQUIPMENT,
                    null,
                    null,
                    Map.of(),
                    "/devices"
                ),
                TemplatePanels.power(),
                TemplatePanels.quality()
            )
        );
    }

    private Template workspaceMatrix() {
        return template(
            TaskTemplateId.WORKSPACE_MATRIX,
            "Workspace equipment matrix",
            "Review the intersection of current resource grants",
            TemplatePersona.MANAGER,
            List.of("Service", "Property"),
            CapabilityPeriod.LAST_24_HOURS,
            HOURS_PER_DAY,
            List.of(
                TemplatePanels.panel(
                    "matrix",
                    WidgetType.LOCATION_MATRIX,
                    "Authorized equipment matrix",
                    TemplateSlot.EQUIPMENT,
                    null,
                    null,
                    Map.of(),
                    "/devices"
                ),
                TemplatePanels.incidents(),
                TemplatePanels.maintenance()
            )
        );
    }

    private Template authorizedCohort() {
        return template(
            TaskTemplateId.AUTHORIZED_COHORT,
            "Authorized cohort",
            "Compare only currently authorized equipment",
            TemplatePersona.ANALYST,
            List.of("Workshop", "IT"),
            CapabilityPeriod.LAST_7_DAYS,
            HOURS_PER_DAY,
            List.of(TemplatePanels.count(), TemplatePanels.power(), TemplatePanels.quality())
        );
    }

    private Template confirmedProduction() {
        return template(
            TaskTemplateId.LAUNDRY_WORKSHOP,
            "Confirmed production periods",
            "Review confirmed cycles, observed downtime and energy per cycle",
            TemplatePersona.OPERATOR,
            List.of("Laundry", "Workshop"),
            CapabilityPeriod.LAST_7_DAYS,
            HOURS_PER_DAY,
            List.of(
                TemplatePanels.panel(
                    "operations",
                    WidgetType.UPTIME_OR_CYCLE,
                    "Confirmed cycles and observation",
                    TemplateSlot.EQUIPMENT,
                    null,
                    null,
                    Map.of(),
                    "/devices"
                ),
                TemplatePanels.panel(
                    "energy",
                    WidgetType.ENERGY_PERIOD,
                    "Covered energy",
                    TemplateSlot.EQUIPMENT,
                    null,
                    null,
                    Map.of(),
                    "/devices"
                ),
                TemplatePanels.incidents(),
                TemplatePanels.maintenance()
            )
        );
    }

    private Template template(
        TaskTemplateId id,
        String title,
        String task,
        TemplatePersona persona,
        List<String> segments,
        CapabilityPeriod period,
        int hours,
        List<Panel> panels
    ) {
        return new Template(
            id.wireValue(),
            TEMPLATE_VERSION,
            title,
            task,
            persona.title(),
            segments,
            true,
            "Bind authorized equipment before preview. Missing measurements remain unavailable; persona labels do not grant rights.",
            period.name(),
            hours,
            slots(TemplateSlot.values()),
            panels
        );
    }

    private static List<String> slots(TemplateSlot... slots) {
        return Arrays.stream(slots).map(TemplateSlot::wireValue).toList();
    }
}
