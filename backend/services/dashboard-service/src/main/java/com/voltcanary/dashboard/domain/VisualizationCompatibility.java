package com.voltcanary.dashboard.domain;

import java.util.List;

public final class VisualizationCompatibility {

    private VisualizationCompatibility() {}

    public static List<String> choices(String type) {
        return choices(WidgetType.of(type)).stream().map(WidgetVisualization::wireValue).toList();
    }

    static List<WidgetVisualization> choices(WidgetType type) {
        return switch (type) {
            case FLEET_COUNT, QUALITY_AND_FRESHNESS -> List.of(
                WidgetVisualization.NUMBER,
                WidgetVisualization.BAR,
                WidgetVisualization.HORIZONTAL_BAR,
                WidgetVisualization.STACKED_BAR,
                WidgetVisualization.PIE,
                WidgetVisualization.DONUT
            );
            case TIME_SERIES -> List.of(
                WidgetVisualization.LINE,
                WidgetVisualization.AREA,
                WidgetVisualization.BAR,
                WidgetVisualization.HORIZONTAL_BAR
            );
            case VEHICLE_TIMELINE -> List.of(WidgetVisualization.LIST, WidgetVisualization.LINE);
            case ENERGY_PERIOD -> List.of(
                WidgetVisualization.NUMBER,
                WidgetVisualization.BAR,
                WidgetVisualization.HORIZONTAL_BAR,
                WidgetVisualization.PIE,
                WidgetVisualization.DONUT
            );
            case LATEST_VALUE, METRIC_SUMMARY, ESTIMATED_COST, UPTIME_OR_CYCLE -> List.of(
                WidgetVisualization.NUMBER
            );
            default -> List.of();
        };
    }
}
