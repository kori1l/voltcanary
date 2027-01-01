package com.voltcanary.dashboard.templates;

import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Models choose ordered template keys and sizes, never coordinates or executable queries. */
public final class DashboardTemplateLayout {

    static final int MAX_PANELS = 12;
    static final int MIN_PANEL_ROWS = 1;
    static final int MAX_PANEL_ROWS = 12;
    private static final int DEFAULT_PANEL_ROWS = 4;

    public record Panel(String key, String width, Integer height) {}

    public List<DashboardTaskTemplates.Panel> select(
        DashboardTaskTemplates.Template template,
        List<Panel> layout
    ) {
        if (layout == null) {
            return template.panels();
        }
        if (layout.isEmpty() || layout.size() > MAX_PANELS) {
            throw invalid("Select 1–12 template panels");
        }
        Set<String> seen = new HashSet<>();
        return layout
            .stream()
            .map(item -> {
                if (item == null || item.key() == null || !seen.add(item.key())) {
                    throw invalid("Panel keys must be distinct");
                }
                if (item.width() != null && PanelWidth.named(item.width()).isEmpty()) {
                    throw invalid("Panel width must be FULL, HALF or THIRD");
                }
                if (
                    item.height() != null &&
                    (item.height() < MIN_PANEL_ROWS || item.height() > MAX_PANEL_ROWS)
                ) {
                    throw invalid("Panel height must be 1–12 rows");
                }
                return template
                    .panels()
                    .stream()
                    .filter(panel -> panel.key().equals(item.key()))
                    .findFirst()
                    .orElseThrow(() -> invalid("Panel key is not part of the selected template"));
            })
            .toList();
    }

    /** Fills every row from the left and starts a new one below the tallest panel of the last row. */
    Map<String, List<Map<String, Object>>> place(List<Panel> panels) {
        var layouts = new LinkedHashMap<String, List<Map<String, Object>>>();
        for (LayoutBreakpoint breakpoint : LayoutBreakpoint.values()) {
            layouts.put(breakpoint.key(), positions(panels, breakpoint.columns()));
        }
        return layouts;
    }

    private static List<Map<String, Object>> positions(List<Panel> panels, int columns) {
        List<Map<String, Object>> placed = new ArrayList<>();
        int x = 0;
        int y = 0;
        int rowHeight = 0;
        for (Panel panel : panels) {
            int width = PanelWidth.named(panel.width()).orElse(PanelWidth.FULL).columnsOf(columns);
            int height = panel.height() == null ? DEFAULT_PANEL_ROWS : panel.height();
            if (x + width > columns) {
                y += rowHeight;
                x = 0;
                rowHeight = 0;
            }
            placed.add(Map.of("widgetId", panel.key(), "x", x, "y", y, "w", width, "h", height));
            x += width;
            rowHeight = Math.max(rowHeight, height);
        }
        return placed;
    }

    private DashboardFailure invalid(String message) {
        return new DashboardFailure(DashboardFailureCode.VALIDATION_ERROR, message, "panelLayout");
    }
}
