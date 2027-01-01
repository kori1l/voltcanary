package com.voltcanary.aiagent.domain.outcome;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Typed placements in reading order. Every widget must be placed once at every breakpoint. */
final class DashboardLayouts {

    record Placement(String widgetId, int x, int y, int columns, int rows) {
        long right() {
            return (long) x + columns;
        }

        long bottom() {
            return (long) y + rows;
        }

        boolean overlaps(Placement other) {
            return (
                x < other.right() && other.x < right() && y < other.bottom() && other.y < bottom()
            );
        }
    }

    private static final String WIDGET_ID = "widgetId";
    static final String X = "x";
    static final String Y = "y";
    static final String COLUMNS = "w";
    static final String ROWS = "h";

    private final Map<DashboardBreakpoint, List<Placement>> placements;

    private DashboardLayouts(Map<DashboardBreakpoint, List<Placement>> placements) {
        this.placements = placements;
    }

    /** Reads only complete breakpoints. Each malformed one is reported and then left out. */
    static DashboardLayouts read(
        JsonNode layouts,
        Set<String> widgetIds,
        Consumer<VerificationFailure> failures
    ) {
        layouts.fieldNames().forEachRemaining(name -> {
            if (DashboardBreakpoint.recognized(name).isEmpty()) {
                failures.accept(VerificationFailure.of(VerificationCheck.LAYOUT_STRUCTURE));
            }
        });
        var result = new EnumMap<DashboardBreakpoint, List<Placement>>(DashboardBreakpoint.class);
        for (var breakpoint : DashboardBreakpoint.values()) {
            var parsed = parse(layouts.path(breakpoint.wireValue()), widgetIds);
            if (parsed == null) {
                failures.accept(
                    VerificationFailure.layout(VerificationCheck.LAYOUT_STRUCTURE, breakpoint, null)
                );
            } else {
                result.put(breakpoint, parsed);
            }
        }
        return new DashboardLayouts(result);
    }

    Set<DashboardBreakpoint> breakpoints() {
        return placements.keySet();
    }

    List<Placement> at(DashboardBreakpoint breakpoint) {
        return placements.getOrDefault(breakpoint, List.of());
    }

    Placement find(DashboardBreakpoint breakpoint, String widgetId) {
        return at(breakpoint)
            .stream()
            .filter(placement -> placement.widgetId().equals(widgetId))
            .findFirst()
            .orElse(null);
    }

    List<String> order(DashboardBreakpoint breakpoint) {
        return at(breakpoint).stream().map(Placement::widgetId).toList();
    }

    private static List<Placement> parse(JsonNode layout, Set<String> widgetIds) {
        if (!layout.isArray()) {
            return null;
        }
        var result = new ArrayList<Placement>();
        var placed = new HashSet<String>();
        for (var item : layout) {
            var id = item.path(WIDGET_ID);
            if (
                !id.isTextual() ||
                !widgetIds.contains(id.textValue()) ||
                !placed.add(id.textValue())
            ) {
                return null;
            }
            for (String coordinate : List.of(X, Y, COLUMNS, ROWS)) {
                var value = item.path(coordinate);
                if (!value.isIntegralNumber() || !value.canConvertToInt()) {
                    return null;
                }
            }
            result.add(
                new Placement(
                    id.textValue(),
                    item.path(X).intValue(),
                    item.path(Y).intValue(),
                    item.path(COLUMNS).intValue(),
                    item.path(ROWS).intValue()
                )
            );
        }
        if (!placed.equals(widgetIds)) {
            return null;
        }
        result.sort(Comparator.comparingInt(Placement::y).thenComparingInt(Placement::x));
        return List.copyOf(result);
    }
}
