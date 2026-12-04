package com.voltcanary.dashboard.i18n;

import com.voltcanary.common.web.LocalizedMessages;

/** Stable presentation keys with invariant English fallback for schemas and model context. */
public enum WidgetCatalogText {
    GROUP_HEADER("dashboards.widgetSettingGroups.header"),
    LABEL_SHOW_TITLE("dashboards.widgetSettings.showTitle.label"),
    GROUP_EVIDENCE_DETAILS("dashboards.widgetSettingGroups.evidenceDetails"),
    LABEL_SHOW_DETAILS("dashboards.widgetSettings.showDetails.label"),
    GROUP_LABELS_AND_LEGEND("dashboards.widgetSettingGroups.labelsAndLegend"),
    LABEL_SHOW_LEGEND("dashboards.widgetSettings.showLegend.label"),
    GROUP_CHART("dashboards.widgetSettingGroups.chart"),
    LABEL_SHOW_AXES("dashboards.widgetSettings.showAxes.label"),
    GROUP_EXPLANATIONS("dashboards.widgetSettingGroups.explanations"),
    LABEL_SHOW_CALCULATION("dashboards.widgetSettings.showCalculation.label"),
    GROUP_COMPARISON("dashboards.widgetSettingGroups.comparison"),
    LABEL_SHOW_COMPARISON("dashboards.widgetSettings.showComparison.label"),
    GROUP_MAP("dashboards.widgetSettingGroups.map"),
    LABEL_FOLLOW("dashboards.widgetSettings.follow.label"),
    LABEL_SHOW_MAP_DETAILS("dashboards.widgetSettings.showMapDetails.label"),
    LABEL_SHOW_MAP_NOTICES("dashboards.widgetSettings.showMapNotices.label"),
    GROUP_RECORD_DETAILS("dashboards.widgetSettingGroups.recordDetails"),
    LABEL_SHOW_RECORD_TIME("dashboards.widgetSettings.showRecordTime.label"),
    LABEL_SHOW_MAINTENANCE_FLAGS("dashboards.widgetSettings.showMaintenanceFlags.label"),
    GROUP_SUMMARY("dashboards.widgetSettingGroups.summary"),
    LABEL_COMPACT_OPERATIONS("dashboards.widgetSettings.compactOperations.label"),
    GROUP_PREDICTION_DETAILS("dashboards.widgetSettingGroups.predictionDetails"),
    LABEL_SHOW_PREDICTION_MODEL("dashboards.widgetSettings.showPredictionModel.label"),
    LABEL_SHOW_PREDICTION_TIME("dashboards.widgetSettings.showPredictionTime.label"),
    GROUP_VALUE_CARD("dashboards.widgetSettingGroups.valueCard"),
    LABEL_COMPACT("dashboards.widgetSettings.compact.label"),
    GROUP_MAP_TOOLTIP_FIELDS("dashboards.widgetSettingGroups.mapTooltipFields"),
    LABEL_MAP_FIELDS("dashboards.widgetSettings.mapFields.label"),
    LABEL_PREDICTION_SORT("dashboards.widgetSettings.predictionSort.label"),
    GROUP_STATE_LABELS("dashboards.widgetSettingGroups.stateLabels"),
    LABEL_TRUE_LABEL("dashboards.widgetSettings.trueLabel.label"),
    LABEL_FALSE_LABEL("dashboards.widgetSettings.falseLabel.label"),
    CHOICE_COMPACT_AUTO("dashboards.widgetSettings.compact.choice.auto"),
    CHOICE_COMPACT_TRUE("dashboards.widgetSettings.compact.choice.true"),
    CHOICE_COMPACT_FALSE("dashboards.widgetSettings.compact.choice.false"),
    CHOICE_PREDICTION_SORT_RECENT("dashboards.widgetSettings.predictionSort.choice.RECENT"),
    CHOICE_PREDICTION_SORT_RISK_DESC("dashboards.widgetSettings.predictionSort.choice.RISK_DESC");

    private static final String BUNDLE = "widget-catalog-text";
    private final String key;

    WidgetCatalogText(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }

    public String invariantText() {
        return LocalizedMessages.invariant(BUNDLE, key);
    }
}
