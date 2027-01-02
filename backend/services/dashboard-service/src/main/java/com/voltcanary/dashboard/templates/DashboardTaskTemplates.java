package com.voltcanary.dashboard.templates;

import static com.voltcanary.dashboard.templates.TemplateSegment.CAFE;
import static com.voltcanary.dashboard.templates.TemplateSegment.HOME;
import static com.voltcanary.dashboard.templates.TemplateSegment.IT;
import static com.voltcanary.dashboard.templates.TemplateSegment.LAUNDRY;
import static com.voltcanary.dashboard.templates.TemplateSegment.PROPERTY;
import static com.voltcanary.dashboard.templates.TemplateSegment.SERVICE;
import static com.voltcanary.dashboard.templates.TemplateSegment.STORE;
import static com.voltcanary.dashboard.templates.TemplateSegment.WORKSHOP;

import com.voltcanary.dashboard.contract.QueryTypes.CompareMode;
import com.voltcanary.dashboard.domain.CapabilityPeriod;
import com.voltcanary.dashboard.domain.WidgetType;
import com.voltcanary.dashboard.i18n.DashboardMessages;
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
            DashboardMessages.TEMPLATE_SHIFT_TITLE.text(),
            DashboardMessages.TEMPLATE_SHIFT_TASK.text(),
            TemplatePersona.MANAGER,
            TemplateSegment.titles(CAFE, STORE, LAUNDRY, PROPERTY),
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
            DashboardMessages.TEMPLATE_MY_DEVICES_TITLE.text(),
            DashboardMessages.TEMPLATE_MY_DEVICES_TASK.text(),
            TemplatePersona.OWNER,
            TemplateSegment.titles(HOME, WORKSHOP, IT),
            CapabilityPeriod.LAST_24_HOURS,
            HOURS_PER_DAY,
            List.of(
                TemplatePanels.latest(
                    "power",
                    DashboardMessages.TEMPLATE_PANEL_LATEST_POWER.text(),
                    "activePowerW",
                    "W"
                ),
                TemplatePanels.incidents(),
                TemplatePanels.power(),
                TemplatePanels.quality()
            )
        );
    }

    private Template refrigeration() {
        return template(
            TaskTemplateId.REFRIGERATION,
            DashboardMessages.TEMPLATE_REFRIGERATION_TITLE.text(),
            DashboardMessages.TEMPLATE_REFRIGERATION_TASK.text(),
            TemplatePersona.MANAGER,
            TemplateSegment.titles(CAFE, STORE, HOME),
            CapabilityPeriod.LAST_24_HOURS,
            HOURS_PER_DAY,
            List.of(
                TemplatePanels.latest(
                    "temperature",
                    DashboardMessages.TEMPLATE_PANEL_LATEST_TEMPERATURE.text(),
                    "temperatureC",
                    "C"
                ),
                TemplatePanels.panel(
                    "temperature-series",
                    WidgetType.TIME_SERIES,
                    DashboardMessages.TEMPLATE_PANEL_TEMPERATURE_HISTORY.text(),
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
            DashboardMessages.TEMPLATE_TECHNICIAN_TITLE.text(),
            DashboardMessages.TEMPLATE_TECHNICIAN_TASK.text(),
            TemplatePersona.TECHNICIAN,
            TemplateSegment.titles(SERVICE, PROPERTY, WORKSHOP, IT),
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
                    DashboardMessages.TEMPLATE_PANEL_TASK_CONTEXT.text(),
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
            DashboardMessages.TEMPLATE_ENERGY_TITLE.text(),
            DashboardMessages.TEMPLATE_ENERGY_TASK.text(),
            TemplatePersona.OWNER.title(),
            TemplateSegment.titles(CAFE, STORE, LAUNDRY, PROPERTY, WORKSHOP, IT, SERVICE, HOME),
            manifests
                .find(WidgetType.ENERGY_PERIOD.wireValue(), WIDGET_MANIFEST_VERSION)
                .map(item -> item.supported())
                .orElse(false),
            DashboardMessages.TEMPLATE_ENERGY_EXPLANATION.text(),
            CapabilityPeriod.LAST_7_DAYS.name(),
            HOURS_PER_DAY,
            slots(TemplateSlot.PRIMARY, TemplateSlot.EQUIPMENT),
            List.of(
                TemplatePanels.panel(
                    "energy",
                    WidgetType.ENERGY_PERIOD,
                    DashboardMessages.TEMPLATE_PANEL_COVERED_ENERGY_CONSUMPTION.text(),
                    TemplateSlot.EQUIPMENT,
                    null,
                    null,
                    Map.of("compare", Map.of("mode", CompareMode.PREVIOUS.name())),
                    "/devices"
                ),
                TemplatePanels.panel(
                    "peak",
                    WidgetType.PEAK_AND_RANKING,
                    DashboardMessages.TEMPLATE_PANEL_RECORDED_PEAK_AND_RANKING.text(),
                    TemplateSlot.EQUIPMENT,
                    null,
                    null,
                    Map.of(),
                    "/devices"
                ),
                TemplatePanels.panel(
                    "cost",
                    WidgetType.ESTIMATED_COST,
                    DashboardMessages.TEMPLATE_PANEL_ESTIMATED_ENERGY_COST.text(),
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
            DashboardMessages.TEMPLATE_WORKSPACE_MATRIX_TITLE.text(),
            DashboardMessages.TEMPLATE_WORKSPACE_MATRIX_TASK.text(),
            TemplatePersona.MANAGER,
            TemplateSegment.titles(SERVICE, PROPERTY),
            CapabilityPeriod.LAST_24_HOURS,
            HOURS_PER_DAY,
            List.of(
                TemplatePanels.panel(
                    "matrix",
                    WidgetType.LOCATION_MATRIX,
                    DashboardMessages.TEMPLATE_PANEL_AUTHORIZED_EQUIPMENT_MATRIX.text(),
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
            DashboardMessages.TEMPLATE_AUTHORIZED_COHORT_TITLE.text(),
            DashboardMessages.TEMPLATE_AUTHORIZED_COHORT_TASK.text(),
            TemplatePersona.ANALYST,
            TemplateSegment.titles(WORKSHOP, IT),
            CapabilityPeriod.LAST_7_DAYS,
            HOURS_PER_DAY,
            List.of(TemplatePanels.count(), TemplatePanels.power(), TemplatePanels.quality())
        );
    }

    private Template confirmedProduction() {
        return template(
            TaskTemplateId.LAUNDRY_WORKSHOP,
            DashboardMessages.TEMPLATE_LAUNDRY_WORKSHOP_TITLE.text(),
            DashboardMessages.TEMPLATE_LAUNDRY_WORKSHOP_TASK.text(),
            TemplatePersona.OPERATOR,
            TemplateSegment.titles(LAUNDRY, WORKSHOP),
            CapabilityPeriod.LAST_7_DAYS,
            HOURS_PER_DAY,
            List.of(
                TemplatePanels.panel(
                    "operations",
                    WidgetType.UPTIME_OR_CYCLE,
                    DashboardMessages.TEMPLATE_PANEL_CONFIRMED_CYCLES.text(),
                    TemplateSlot.EQUIPMENT,
                    null,
                    null,
                    Map.of(),
                    "/devices"
                ),
                TemplatePanels.panel(
                    "energy",
                    WidgetType.ENERGY_PERIOD,
                    DashboardMessages.TEMPLATE_PANEL_COVERED_ENERGY.text(),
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
            DashboardMessages.TEMPLATE_EXPLANATION.text(),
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
