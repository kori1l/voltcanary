package com.voltcanary.dashboard.templates;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.dashboard.domain.WidgetCapabilities;
import com.voltcanary.dashboard.domain.WidgetSettingKey;
import com.voltcanary.dashboard.domain.WidgetType;
import com.voltcanary.dashboard.templates.DashboardCompositionPreparation.Panel;
import java.util.EnumMap;
import lombok.RequiredArgsConstructor;

/** Presentation part of a composed widget: separate fields of the choice, then its settings. */
@RequiredArgsConstructor
final class PanelPresentation {

    private final ObjectMapper mapper;

    void header(Panel panel, WidgetType type, ObjectNode presentation) {
        presentation.put(
            WidgetSettingKey.SHOW_TITLE.wireValue(),
            panel.showTitle() == null ? type != WidgetType.VEHICLE_MAP : panel.showTitle()
        );
        if (panel.compact() != null) {
            presentation.put(WidgetSettingKey.COMPACT.wireValue(), panel.compact());
        }
    }

    void position(Panel panel, ObjectNode presentation) {
        if (panel.vehicleField() != null) {
            presentation.put("vehicleField", panel.vehicleField());
        }
        if (panel.showMapNotices() != null) {
            presentation.put(WidgetSettingKey.SHOW_MAP_NOTICES.wireValue(), panel.showMapNotices());
        }
        presentation
            .put(
                WidgetSettingKey.SHOW_MAP_DETAILS.wireValue(),
                panel.showMapDetails() != null && panel.showMapDetails()
            )
            .put(WidgetSettingKey.FOLLOW.wireValue(), true);
    }

    void settings(Panel panel, ObjectNode presentation) {
        JsonNode settings = mapper.valueToTree(panel.settings());
        WidgetCapabilities.validate(panel.type(), settings, true);
        var separateFields = new EnumMap<WidgetSettingKey, Object>(WidgetSettingKey.class);
        separateFields.put(WidgetSettingKey.SHOW_TITLE, panel.showTitle());
        separateFields.put(WidgetSettingKey.SHOW_MAP_DETAILS, panel.showMapDetails());
        separateFields.put(WidgetSettingKey.SHOW_MAP_NOTICES, panel.showMapNotices());
        separateFields.put(WidgetSettingKey.COMPACT, panel.compact());
        separateFields.forEach((key, value) -> {
            if (value != null && settings.has(key.wireValue())) {
                throw CompositionPanelCompiler.invalid(
                    "Do not supply the same setting in both settings and legacy fields"
                );
            }
        });
        settings.fields().forEachRemaining(entry -> {
            if (entry.getValue().isNull()) {
                reset(panel, presentation, entry.getKey());
            } else {
                presentation.set(entry.getKey(), entry.getValue());
            }
        });
    }

    /** An explicit null returns the setting to the default of the widget. */
    private void reset(Panel panel, ObjectNode presentation, String key) {
        Object fallback = WidgetCapabilities.forType(panel.type())
            .settings()
            .stream()
            .filter(setting -> setting.key().equals(key))
            .findFirst()
            .map(WidgetCapabilities.Setting::defaultValue)
            .orElse(null);
        if (fallback == null) {
            presentation.remove(key);
        } else {
            presentation.set(key, mapper.valueToTree(fallback));
        }
    }
}
