package com.voltcanary.aiagent.domain.outcome;

import java.util.Map;
import java.util.Set;

/**
 * Compiler-owned upper bound on differences between the base and the candidate. It never proves that a
 * goal was achieved: {@link ExpectedOutcome} does that.
 */
public record DashboardChangeMask(
    Set<DashboardField> dashboard,
    Map<String, WidgetChanges> widgets
) {
    public DashboardChangeMask {
        dashboard = Set.copyOf(dashboard);
        widgets = Map.copyOf(widgets);
    }

    /** Layouts may move only when the inventory, order or size of a widget changes. */
    public boolean permitsReflow() {
        return widgets.values().stream().anyMatch(WidgetChanges::affectsLayout);
    }

    boolean permits(String widgetId, WidgetChanges.Kind kind) {
        var changes = widgets.get(widgetId);
        return changes != null && changes.kind() == kind;
    }

    boolean permits(String widgetId, WidgetField field) {
        var changes = widgets.get(widgetId);
        return changes != null && changes.fields().contains(field);
    }

    /** Whether the widget may take another place relative to the untouched ones. */
    boolean movable(String widgetId) {
        return permits(widgetId, WidgetChanges.Kind.CREATE) || permits(widgetId, WidgetField.ORDER);
    }
}
