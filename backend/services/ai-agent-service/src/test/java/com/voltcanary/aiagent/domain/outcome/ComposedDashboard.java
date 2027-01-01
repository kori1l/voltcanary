package com.voltcanary.aiagent.domain.outcome;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;

/**
 * Test stand-in for the owner's composition: same definition shape and row packing. Column counts and
 * packing are written out here on purpose, independent of the verifier's own vocabulary.
 */
public final class ComposedDashboard {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Map<String, Integer> COLUMNS = Map.of(
        "desktop",
        12,
        "tablet",
        6,
        "mobile",
        1
    );

    private ComposedDashboard() {}

    /** Panels use the fields of the owner's preparation request, with resolved device IDs. */
    public static ObjectNode definition(
        String name,
        String period,
        List<String> devices,
        List<? extends Map<String, ?>> panels
    ) {
        return definition(name, period, devices, panels, Map.of());
    }

    /** Sources map catalogue IDs to external ones; a device without a choice has "feed-<device>". */
    public static ObjectNode definition(
        String name,
        String period,
        List<String> devices,
        List<? extends Map<String, ?>> panels,
        Map<String, String> sources
    ) {
        var definition = JSON.createObjectNode();
        definition.put("schemaVersion", 1).put("name", name).put("description", "");
        var context = definition.putObject("defaultContext");
        context.set("scope", scope(devices));
        context.set("time", time(period));
        definition.putArray("sections");
        var widgets = definition.putArray("widgets");
        for (var panel : panels) {
            widgets.add(widget(panel, period, devices, sources));
        }
        var layouts = definition.putObject("layouts");
        COLUMNS.forEach((breakpoint, columns) -> layouts.set(breakpoint, pack(panels, columns)));
        definition.putArray("screens");
        return definition;
    }

    private static ObjectNode widget(
        Map<String, ?> panel,
        String period,
        List<String> devices,
        Map<String, String> external
    ) {
        String type = (String) panel.get("type");
        var selected = panel.containsKey("deviceIds")
            ? ((List<?>) panel.get("deviceIds")).stream().map(String::valueOf).toList()
            : devices;
        var widget = JSON.createObjectNode();
        widget
            .put("id", (String) panel.get("key"))
            .put("type", type)
            .put("typeVersion", 1);
        widget.put("title", (String) panel.get("title"));
        widget.set("binding", scope(selected));
        var query = widget.putObject("query");
        query.set(
            "time",
            time(panel.containsKey("period") ? (String) panel.get("period") : period)
        );
        var presentation = widget
            .putObject("presentation")
            .put("showTitle", !type.equals("vehicle-map"));
        copy(panel, "visualization", presentation);
        copy(panel, "vehicleField", presentation);
        copy(panel, "metric", query);
        copy(panel, "unit", query);
        if (panel.containsKey("metric")) {
            query.put("reducer", "RAW");
            if (type.equals("time-series")) {
                var series = query.putArray("series");
                for (String device : selected) {
                    series
                        .addObject()
                        .put("deviceId", device)
                        .put("metric", (String) panel.get("metric"));
                }
            }
        }
        if (type.startsWith("vehicle-")) {
            presentation.put("showMapDetails", false).put("follow", true);
            if (selected.size() == 1) {
                query.put(
                    "sourceId",
                    external.getOrDefault(
                        String.valueOf(panel.get("sourceId")),
                        "feed-" + selected.getFirst()
                    )
                );
            } else {
                var sources = query.putObject("vehicleSources");
                for (String device : selected) {
                    sources.put(device, "feed-" + device);
                }
            }
        }
        if (panel.get("settings") instanceof Map<?, ?> settings) {
            settings.forEach((key, value) -> {
                if (value == null) {
                    presentation.remove((String) key);
                } else {
                    presentation.set((String) key, JSON.valueToTree(value));
                }
            });
        }
        widget.putObject("navigation");
        var payload = widget.putObject("payload");
        copy(panel, "text", payload);
        return widget;
    }

    private static JsonNode pack(List<? extends Map<String, ?>> panels, int columns) {
        var layout = JSON.createArrayNode();
        int x = 0;
        int y = 0;
        int row = 0;
        for (var panel : panels) {
            String size = panel.containsKey("width") ? (String) panel.get("width") : "FULL";
            int width = Math.max(
                1,
                columns / (size.equals("HALF") ? 2 : size.equals("THIRD") ? 3 : 1)
            );
            int height = panel.containsKey("height") ? (Integer) panel.get("height") : 4;
            if (x + width > columns) {
                y += row;
                x = 0;
                row = 0;
            }
            layout
                .addObject()
                .put("widgetId", (String) panel.get("key"))
                .put("x", x)
                .put("y", y)
                .put("w", width)
                .put("h", height);
            x += width;
            row = Math.max(row, height);
        }
        return layout;
    }

    private static void copy(Map<String, ?> panel, String field, ObjectNode target) {
        if (panel.get(field) instanceof String value) {
            target.put(field, value);
        }
    }

    private static ObjectNode scope(List<String> devices) {
        var scope = JSON.createObjectNode().put("mode", "FIXED");
        devices.forEach(scope.putArray("deviceIds")::add);
        return scope;
    }

    private static ObjectNode time(String period) {
        return JSON.createObjectNode()
            .put("mode", "RELATIVE")
            .put("preset", period)
            .put("timezone", "UTC");
    }
}
