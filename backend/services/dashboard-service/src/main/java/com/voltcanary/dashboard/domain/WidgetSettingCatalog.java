package com.voltcanary.dashboard.domain;

import com.voltcanary.common.business.dashboard.WidgetSettingType;
import com.voltcanary.dashboard.domain.WidgetCapabilities.Choice;
import com.voltcanary.dashboard.domain.WidgetCapabilities.Setting;
import com.voltcanary.dashboard.i18n.WidgetCatalogText;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Which widgets offer which presentation setting, in the order of the editor. */
final class WidgetSettingCatalog {

    static final int MAX_FIELD_KEY_CHARACTERS = 100;
    private static final int MAX_STATE_LABEL_CHARACTERS = 80;
    private static final String AUTOMATIC = "auto";

    private record Rule(Set<WidgetType> types, Setting setting) {}

    private static final List<Rule> RULES = List.of(
        rule(
            EnumSet.allOf(WidgetType.class),
            flag(
                WidgetSettingKey.SHOW_TITLE,
                WidgetSettingSection.GENERAL,
                WidgetCatalogText.GROUP_HEADER,
                WidgetCatalogText.LABEL_SHOW_TITLE,
                false
            )
        ),
        rule(
            EnumSet.allOf(WidgetType.class),
            flag(
                WidgetSettingKey.SHOW_DETAILS,
                WidgetSettingSection.GENERAL,
                WidgetCatalogText.GROUP_EVIDENCE_DETAILS,
                WidgetCatalogText.LABEL_SHOW_DETAILS,
                false
            )
        ),
        rule(
            EnumSet.of(
                WidgetType.TIME_SERIES,
                WidgetType.FLEET_COUNT,
                WidgetType.QUALITY_AND_FRESHNESS,
                WidgetType.ENERGY_PERIOD,
                WidgetType.VEHICLE_VALUE,
                WidgetType.LATEST_VALUE,
                WidgetType.UPTIME_OR_CYCLE
            ),
            flag(
                WidgetSettingKey.SHOW_LEGEND,
                WidgetSettingSection.APPEARANCE,
                WidgetCatalogText.GROUP_LABELS_AND_LEGEND,
                WidgetCatalogText.LABEL_SHOW_LEGEND,
                false
            )
        ),
        rule(
            EnumSet.of(
                WidgetType.TIME_SERIES,
                WidgetType.FLEET_COUNT,
                WidgetType.QUALITY_AND_FRESHNESS,
                WidgetType.ENERGY_PERIOD
            ),
            flag(
                WidgetSettingKey.SHOW_AXES,
                WidgetSettingSection.APPEARANCE,
                WidgetCatalogText.GROUP_CHART,
                WidgetCatalogText.LABEL_SHOW_AXES,
                true
            )
        ),
        rule(
            EnumSet.of(
                WidgetType.FLEET_COUNT,
                WidgetType.QUALITY_AND_FRESHNESS,
                WidgetType.LATEST_VALUE,
                WidgetType.METRIC_SUMMARY,
                WidgetType.ENERGY_PERIOD,
                WidgetType.PEAK_AND_RANKING,
                WidgetType.ESTIMATED_COST,
                WidgetType.UPTIME_OR_CYCLE
            ),
            flag(
                WidgetSettingKey.SHOW_CALCULATION,
                WidgetSettingSection.APPEARANCE,
                WidgetCatalogText.GROUP_EXPLANATIONS,
                WidgetCatalogText.LABEL_SHOW_CALCULATION,
                false
            )
        ),
        rule(
            EnumSet.of(WidgetType.ENERGY_PERIOD, WidgetType.METRIC_SUMMARY),
            flag(
                WidgetSettingKey.SHOW_COMPARISON,
                WidgetSettingSection.APPEARANCE,
                WidgetCatalogText.GROUP_COMPARISON,
                WidgetCatalogText.LABEL_SHOW_COMPARISON,
                false
            )
        ),
        rule(
            EnumSet.of(
                WidgetType.VEHICLE_VALUE,
                WidgetType.LATEST_VALUE,
                WidgetType.METRIC_SUMMARY
            ),
            compact()
        ),
        rule(
            EnumSet.of(WidgetType.VEHICLE_MAP),
            flag(
                WidgetSettingKey.FOLLOW,
                WidgetSettingSection.APPEARANCE,
                WidgetCatalogText.GROUP_MAP,
                WidgetCatalogText.LABEL_FOLLOW,
                true
            )
        ),
        rule(
            EnumSet.of(WidgetType.VEHICLE_MAP),
            flag(
                WidgetSettingKey.SHOW_MAP_DETAILS,
                WidgetSettingSection.APPEARANCE,
                WidgetCatalogText.GROUP_MAP,
                WidgetCatalogText.LABEL_SHOW_MAP_DETAILS,
                true
            )
        ),
        rule(
            EnumSet.of(WidgetType.VEHICLE_MAP),
            flag(
                WidgetSettingKey.SHOW_MAP_NOTICES,
                WidgetSettingSection.APPEARANCE,
                WidgetCatalogText.GROUP_MAP,
                WidgetCatalogText.LABEL_SHOW_MAP_NOTICES,
                true
            )
        ),
        rule(EnumSet.of(WidgetType.VEHICLE_MAP), mapFields()),
        rule(
            EnumSet.of(WidgetType.VEHICLE_VALUE, WidgetType.VEHICLE_TIMELINE),
            stateLabel(WidgetSettingKey.TRUE_LABEL, WidgetCatalogText.LABEL_TRUE_LABEL)
        ),
        rule(
            EnumSet.of(WidgetType.VEHICLE_VALUE, WidgetType.VEHICLE_TIMELINE),
            stateLabel(WidgetSettingKey.FALSE_LABEL, WidgetCatalogText.LABEL_FALSE_LABEL)
        ),
        rule(
            EnumSet.of(
                WidgetType.RISK_LIST,
                WidgetType.INCIDENT_LIST,
                WidgetType.MAINTENANCE_AGENDA
            ),
            flag(
                WidgetSettingKey.SHOW_RECORD_TIME,
                WidgetSettingSection.APPEARANCE,
                WidgetCatalogText.GROUP_RECORD_DETAILS,
                WidgetCatalogText.LABEL_SHOW_RECORD_TIME,
                true
            )
        ),
        rule(
            EnumSet.of(WidgetType.MAINTENANCE_AGENDA),
            flag(
                WidgetSettingKey.SHOW_MAINTENANCE_FLAGS,
                WidgetSettingSection.APPEARANCE,
                WidgetCatalogText.GROUP_RECORD_DETAILS,
                WidgetCatalogText.LABEL_SHOW_MAINTENANCE_FLAGS,
                true
            )
        ),
        rule(
            EnumSet.of(WidgetType.UPTIME_OR_CYCLE),
            flag(
                WidgetSettingKey.COMPACT_OPERATIONS,
                WidgetSettingSection.APPEARANCE,
                WidgetCatalogText.GROUP_SUMMARY,
                WidgetCatalogText.LABEL_COMPACT_OPERATIONS,
                false
            )
        ),
        rule(EnumSet.of(WidgetType.PREDICTION_EVIDENCE), predictionSort()),
        rule(
            EnumSet.of(WidgetType.PREDICTION_EVIDENCE),
            flag(
                WidgetSettingKey.SHOW_PREDICTION_MODEL,
                WidgetSettingSection.APPEARANCE,
                WidgetCatalogText.GROUP_PREDICTION_DETAILS,
                WidgetCatalogText.LABEL_SHOW_PREDICTION_MODEL,
                false
            )
        ),
        rule(
            EnumSet.of(WidgetType.PREDICTION_EVIDENCE),
            flag(
                WidgetSettingKey.SHOW_PREDICTION_TIME,
                WidgetSettingSection.APPEARANCE,
                WidgetCatalogText.GROUP_PREDICTION_DETAILS,
                WidgetCatalogText.LABEL_SHOW_PREDICTION_TIME,
                false
            )
        )
    );

    private WidgetSettingCatalog() {}

    static List<Setting> settings(WidgetType type) {
        return RULES.stream()
            .filter(rule -> rule.types().contains(type))
            .map(Rule::setting)
            .toList();
    }

    private static Rule rule(Set<WidgetType> types, Setting setting) {
        return new Rule(types, setting);
    }

    private static Setting flag(
        WidgetSettingKey key,
        WidgetSettingSection section,
        WidgetCatalogText group,
        WidgetCatalogText label,
        boolean fallback
    ) {
        return new Setting(
            key.wireValue(),
            WidgetSettingType.BOOLEAN,
            section,
            group,
            label,
            fallback,
            List.of(),
            null
        );
    }

    private static Setting compact() {
        return new Setting(
            WidgetSettingKey.COMPACT.wireValue(),
            WidgetSettingType.AUTO_BOOLEAN,
            WidgetSettingSection.APPEARANCE,
            WidgetCatalogText.GROUP_VALUE_CARD,
            WidgetCatalogText.LABEL_COMPACT,
            null,
            List.of(
                new Choice(AUTOMATIC, WidgetCatalogText.CHOICE_COMPACT_AUTO),
                new Choice(Boolean.TRUE.toString(), WidgetCatalogText.CHOICE_COMPACT_TRUE),
                new Choice(Boolean.FALSE.toString(), WidgetCatalogText.CHOICE_COMPACT_FALSE)
            ),
            null
        );
    }

    private static Setting mapFields() {
        return new Setting(
            WidgetSettingKey.MAP_FIELDS.wireValue(),
            WidgetSettingType.FIELD_SET,
            WidgetSettingSection.APPEARANCE,
            WidgetCatalogText.GROUP_MAP_TOOLTIP_FIELDS,
            WidgetCatalogText.LABEL_MAP_FIELDS,
            null,
            List.of(),
            MAX_FIELD_KEY_CHARACTERS
        );
    }

    private static Setting stateLabel(WidgetSettingKey key, WidgetCatalogText label) {
        return new Setting(
            key.wireValue(),
            WidgetSettingType.TEXT,
            WidgetSettingSection.APPEARANCE,
            WidgetCatalogText.GROUP_STATE_LABELS,
            label,
            "",
            List.of(),
            MAX_STATE_LABEL_CHARACTERS
        );
    }

    private static Setting predictionSort() {
        return new Setting(
            WidgetSettingKey.PREDICTION_SORT.wireValue(),
            WidgetSettingType.SELECT,
            WidgetSettingSection.APPEARANCE,
            WidgetCatalogText.GROUP_PREDICTION_DETAILS,
            WidgetCatalogText.LABEL_PREDICTION_SORT,
            PredictionSort.RECENT.name(),
            List.of(
                new Choice(
                    PredictionSort.RECENT.name(),
                    WidgetCatalogText.CHOICE_PREDICTION_SORT_RECENT
                ),
                new Choice(
                    PredictionSort.RISK_DESC.name(),
                    WidgetCatalogText.CHOICE_PREDICTION_SORT_RISK_DESC
                )
            ),
            null
        );
    }
}
