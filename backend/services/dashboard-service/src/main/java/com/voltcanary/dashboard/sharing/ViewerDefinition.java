package com.voltcanary.dashboard.sharing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.dashboard.domain.WidgetType;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Removes from a shared definition what its current reader must not learn. */
@RequiredArgsConstructor
final class ViewerDefinition {

    private final ObjectMapper mapper;
    private final Set<UUID> allowedDevices;
    private final boolean owner;

    void reduce(ObjectNode definition) {
        for (var node : definition.path("widgets")) {
            ObjectNode widget = (ObjectNode) node;
            WidgetType type = WidgetType.of(widget.path("type").asText());
            ArrayNode ids = reduceBinding((ObjectNode) widget.path("binding"));
            if (!owner) {
                hideAuthorContent(widget, type);
            }
            ObjectNode query = widget.path("query").isObject()
                ? (ObjectNode) widget.path("query")
                : widget.putObject("query");
            if (type.showsPositions() && ids.isEmpty()) {
                query.remove("sourceId");
            }
            reduceVehicleSources(query);
            reduceSeries(query);
        }
        definition.set("sections", mapper.createArrayNode());
    }

    /** A viewer receives no hidden binding IDs, resource labels or private navigation paths. */
    private ArrayNode reduceBinding(ObjectNode binding) {
        JsonNode original = binding.path("deviceIds").deepCopy();
        ArrayNode ids = binding.putArray("deviceIds");
        original.forEach(device -> {
            if (allowed(device)) {
                ids.add(device.asText());
            }
        });
        binding.remove("locationIds");
        return ids;
    }

    private void hideAuthorContent(ObjectNode widget, WidgetType type) {
        widget.put("title", widget.path("type").asText());
        widget.set("navigation", mapper.createObjectNode());
        widget.set("payload", mapper.createObjectNode());
        if (type.showsConfiguredEvidence()) {
            widget.set("query", mapper.createObjectNode());
        }
    }

    private void reduceVehicleSources(ObjectNode query) {
        if (!query.path("vehicleSources").isObject()) {
            return;
        }
        JsonNode original = query.path("vehicleSources").deepCopy();
        ObjectNode visible = query.putObject("vehicleSources");
        original.fields().forEachRemaining(entry -> {
            if (allowedDevices.contains(UUID.fromString(entry.getKey()))) {
                visible.set(entry.getKey(), entry.getValue());
            }
        });
    }

    private void reduceSeries(ObjectNode query) {
        if (!query.path("series").isArray()) {
            return;
        }
        JsonNode original = query.path("series").deepCopy();
        ArrayNode visible = query.putArray("series");
        original.forEach(series -> {
            if (allowed(series.path("deviceId"))) {
                visible.add(series);
            }
        });
    }

    private boolean allowed(JsonNode device) {
        return allowedDevices.contains(UUID.fromString(device.asText()));
    }
}
