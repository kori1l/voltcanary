package com.voltcanary.aiagent.domain.outcome;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.domain.DashboardCompositionLimits;
import com.voltcanary.aiagent.domain.DashboardOperationValues;
import com.voltcanary.aiagent.domain.DashboardWidgetRole;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** A typed fact that must hold in the candidate, using resolved IDs rather than opaque references. */
public sealed interface ExpectedOutcome {
    /** A fact about one widget. It also justifies touching that widget. */
    sealed interface OfWidget extends ExpectedOutcome {
        String widgetId();
    }

    record WidgetPresent(String widgetId) implements OfWidget {
        public WidgetPresent {
            requireId(widgetId);
        }
    }

    record WidgetRole(String widgetId, DashboardWidgetRole role) implements OfWidget {
        public WidgetRole {
            requireId(widgetId);
            Objects.requireNonNull(role, "Widget role is required");
        }
    }

    record WidgetRemoved(String widgetId) implements OfWidget {
        public WidgetRemoved {
            requireId(widgetId);
        }
    }

    record WidgetValue(String widgetId, WidgetField field, JsonNode expected) implements OfWidget {
        public WidgetValue {
            requireId(widgetId);
            Objects.requireNonNull(expected, "Expected value is required");
            if (field.isGeometry()) {
                throw new IllegalArgumentException(
                    "Use the width, height or order outcome for geometry"
                );
            }
        }
    }

    /** A missing node expects the setting to be absent, which differs from an explicit null. */
    record WidgetSetting(String widgetId, String key, JsonNode expected) implements OfWidget {
        public WidgetSetting {
            requireId(widgetId);
            requireId(key);
            Objects.requireNonNull(expected, "Expected setting is required");
        }
    }

    record WidgetWidth(String widgetId, DashboardOperationValues.Width width) implements OfWidget {
        public WidgetWidth {
            requireId(widgetId);
            Objects.requireNonNull(width, "Expected width is required");
        }
    }

    record WidgetHeight(String widgetId, int rows) implements OfWidget {
        public WidgetHeight {
            requireId(widgetId);
            if (
                rows < DashboardCompositionLimits.MIN_HEIGHT_ROWS ||
                rows > DashboardCompositionLimits.MAX_HEIGHT_ROWS
            ) {
                throw new IllegalArgumentException("Expected height is outside the row limits");
            }
        }
    }

    /** Relative order at every breakpoint. List all widgets to require an exact order. */
    record WidgetOrder(List<String> widgetIds) implements ExpectedOutcome {
        public WidgetOrder {
            widgetIds = List.copyOf(widgetIds);
            if (widgetIds.isEmpty() || new HashSet<>(widgetIds).size() != widgetIds.size()) {
                throw new IllegalArgumentException("Order needs distinct widget IDs");
            }
        }
    }

    record DashboardValue(DashboardField field, JsonNode expected) implements ExpectedOutcome {
        public DashboardValue {
            Objects.requireNonNull(field, "Dashboard field is required");
            Objects.requireNonNull(expected, "Expected value is required");
        }
    }

    private static void requireId(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Outcome identity is required");
        }
    }
}
