package com.voltcanary.dashboard.domain;

import java.util.Locale;

/** Ways to draw the evidence of a widget. */
public enum WidgetVisualization {
    NUMBER,
    BAR,
    HORIZONTAL_BAR,
    STACKED_BAR,
    PIE,
    DONUT,
    LINE,
    AREA,
    LIST;

    public String wireValue() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
