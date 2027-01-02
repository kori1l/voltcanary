package com.voltcanary.dashboard.templates;

import com.voltcanary.dashboard.contract.QueryTypes.IncidentMode;
import com.voltcanary.dashboard.contract.QueryTypes.Preset;
import com.voltcanary.dashboard.contract.QueryTypes.Reducer;
import com.voltcanary.dashboard.contract.QueryTypes.TimeMode;
import com.voltcanary.dashboard.domain.WidgetType;
import com.voltcanary.dashboard.i18n.DashboardMessages;
import com.voltcanary.dashboard.templates.DashboardTaskTemplates.Panel;
import java.util.Map;

/** Panels that several templates share. */
final class TemplatePanels {

    private static final int LISTED_ROWS = 20;

    private TemplatePanels() {}

    static Panel count() {
        return panel(
            "fleet",
            WidgetType.FLEET_COUNT,
            DashboardMessages.TEMPLATE_PANEL_EQUIPMENT_AND_FRESHNESS.text(),
            TemplateSlot.EQUIPMENT,
            null,
            null,
            Map.of(),
            "/devices"
        );
    }

    static Panel incidents() {
        return panel(
            "incidents",
            WidgetType.INCIDENT_LIST,
            DashboardMessages.TEMPLATE_PANEL_ACTIVE_INCIDENTS.text(),
            TemplateSlot.EQUIPMENT,
            null,
            null,
            Map.of("incidentMode", IncidentMode.ACTIVE.name(), "rows", LISTED_ROWS),
            "/alerts"
        );
    }

    static Panel maintenance() {
        return panel(
            "maintenance",
            WidgetType.MAINTENANCE_AGENDA,
            DashboardMessages.TEMPLATE_PANEL_NEXT_MAINTENANCE.text(),
            TemplateSlot.EQUIPMENT,
            null,
            null,
            Map.of(
                "time",
                Map.of(
                    "mode",
                    TimeMode.RELATIVE.name(),
                    "preset",
                    Preset.NEXT_7_DAYS.name(),
                    "timezone",
                    "UTC"
                ),
                "rows",
                LISTED_ROWS
            ),
            "/maintenance"
        );
    }

    static Panel quality() {
        return panel(
            "quality",
            WidgetType.QUALITY_AND_FRESHNESS,
            DashboardMessages.TEMPLATE_PANEL_MEASUREMENT_QUALITY.text(),
            TemplateSlot.EQUIPMENT,
            null,
            null,
            Map.of(),
            "/devices"
        );
    }

    static Panel risk() {
        return panel(
            "risk",
            WidgetType.RISK_LIST,
            DashboardMessages.TEMPLATE_PANEL_RECORDED_RISK.text(),
            TemplateSlot.EQUIPMENT,
            null,
            null,
            Map.of("rows", LISTED_ROWS),
            "/devices"
        );
    }

    static Panel power() {
        return panel(
            "power-history",
            WidgetType.TIME_SERIES,
            DashboardMessages.TEMPLATE_PANEL_POWER_HISTORY.text(),
            TemplateSlot.PRIMARY,
            "activePowerW",
            "W",
            Map.of("reducer", Reducer.RAW.name()),
            "/devices"
        );
    }

    static Panel latest(String key, String title, String metric, String unit) {
        return panel(
            key,
            WidgetType.LATEST_VALUE,
            title,
            TemplateSlot.PRIMARY,
            metric,
            unit,
            Map.of("reducer", Reducer.RAW.name()),
            "/devices"
        );
    }

    static Panel panel(
        String key,
        WidgetType type,
        String title,
        TemplateSlot slot,
        String metric,
        String unit,
        Map<String, Object> query,
        String drillDown
    ) {
        return new Panel(
            key,
            type.wireValue(),
            title,
            slot == null ? null : slot.wireValue(),
            metric,
            unit,
            query,
            drillDown
        );
    }
}
