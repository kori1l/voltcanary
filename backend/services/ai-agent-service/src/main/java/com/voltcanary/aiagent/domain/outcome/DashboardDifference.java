package com.voltcanary.aiagent.domain.outcome;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;

/**
 * One verified difference from the base. Values belong to the reviewed definition, so summaries can be
 * built from facts. A missing node means the field was absent.
 */
public record DashboardDifference(
    Kind kind,
    String widgetId,
    DashboardBreakpoint breakpoint,
    List<String> path,
    JsonNode before,
    JsonNode after
) {
    public enum Kind {
        DASHBOARD_FIELD,
        WIDGET_CREATED,
        WIDGET_REMOVED,
        WIDGET_FIELD,
        LAYOUT_PLACEMENT,
    }

    public DashboardDifference {
        path = List.copyOf(path);
    }

    /** A placement difference is either a size or a position. */
    public boolean changesSize() {
        return (
            kind == Kind.LAYOUT_PLACEMENT &&
            (path.contains(DashboardLayouts.COLUMNS) || path.contains(DashboardLayouts.ROWS))
        );
    }
}
