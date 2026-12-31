package com.voltcanary.dashboard.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.business.dashboard.DashboardScopeMode;
import com.voltcanary.dashboard.contract.QueryTypes.Scope;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardDefinition;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.port.DashboardEvidenceReads;
import com.voltcanary.dashboard.port.DashboardOwnership;
import com.voltcanary.dashboard.query.WidgetQueryDecoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class DefinitionBindings {

    private static final int MAX_RESOURCES_PER_KIND = 500;

    private final DashboardOwnership ownership;
    private final ObjectMapper mapper;
    private final DashboardEvidenceReads reads;

    public DashboardDefinition template(DashboardDefinition definition) {
        ObjectNode tree = mapper.valueToTree(definition);
        tree.putObject("defaultContext");
        tree.putArray("sections");
        for (var node : tree.path("widgets")) {
            ObjectNode widget = (ObjectNode) node;
            widget.putObject("binding").put("mode", DashboardScopeMode.UNBOUND.name());
            widget.putObject("query");
            widget.putObject("navigation");
            widget.putObject("payload");
            widget.put("title", widget.path("type").asText());
        }
        return mapper.convertValue(tree, DashboardDefinition.class);
    }

    public void requireAuthorized(
        String authorization,
        DashboardActor actor,
        DashboardDefinition definition
    ) {
        if (definition.defaultContext().path("scope").hasNonNull("workspaceId")) {
            var decoder = new WidgetQueryDecoder(mapper);
            if (reads == null) {
                throw new DashboardFailure(
                    DashboardFailureCode.NO_ACCESS,
                    "Workspace resource authority unavailable"
                );
            }
            Map<Scope, Set<UUID>> readable = new HashMap<>();
            for (var widget : definition.widgets()) {
                var binding = decoder.scope(widget.binding());
                if (
                    binding.workspaceId() == null ||
                    (actor.organizationWorkspaceId() != null &&
                        (!actor.organizationWorkspaceId().equals(binding.workspaceId()) ||
                            !actor.accountId().equals(binding.accountId())))
                ) {
                    throw new DashboardFailure(
                        DashboardFailureCode.NO_ACCESS,
                        "Explicit collaboration binding required"
                    );
                }
                // Widgets of one dashboard usually share a scope; it is asked for once.
                var ids = readable.computeIfAbsent(binding, scope ->
                    readableDevices(authorization, actor, scope)
                );
                if (!ids.containsAll(binding.deviceIds())) {
                    throw new DashboardFailure(
                        DashboardFailureCode.NO_ACCESS,
                        "Rebind inaccessible equipment before publication"
                    );
                }
            }
            return;
        }
        if (!unavailable(authorization, actor, mapper.valueToTree(definition)).isEmpty()) {
            throw new DashboardFailure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Definition contains inaccessible resource bindings",
                "binding"
            );
        }
    }

    private Set<UUID> readableDevices(String authorization, DashboardActor actor, Scope scope) {
        return reads
            .scope(authorization, actor, scope)
            .devices()
            .stream()
            .map(DashboardEvidenceReads.Device::id)
            .collect(Collectors.toSet());
    }

    public DashboardDefinition safeCopy(
        String authorization,
        DashboardActor actor,
        DashboardDefinition definition
    ) {
        ObjectNode tree = mapper.valueToTree(definition);
        stripCollaboration(tree);
        Set<String> denied = unavailable(authorization, actor, tree);
        if (!denied.isEmpty()) {
            clearDenied(tree.path("defaultContext"), denied);
            for (JsonNode widget : tree.path("widgets")) {
                if (containsDenied(widget, denied)) {
                    ObjectNode object = (ObjectNode) widget;
                    object.set(
                        "binding",
                        mapper.createObjectNode().put("mode", DashboardScopeMode.UNBOUND.name())
                    );
                    object.set("query", mapper.createObjectNode());
                    object.set("navigation", mapper.createObjectNode());
                    clearDenied(object.path("payload"), denied);
                }
            }
            clearDenied(tree.path("sections"), denied);
        }
        return mapper.convertValue(tree, DashboardDefinition.class);
    }

    private void stripCollaboration(JsonNode tree) {
        if (tree.isObject()) {
            ((ObjectNode) tree).remove(
                List.of("workspaceId", "accountId", "authorizationFingerprint")
            );
        }
        tree.forEach(this::stripCollaboration);
    }

    private Set<String> unavailable(String authorization, DashboardActor actor, JsonNode tree) {
        Set<String> deviceIds = new HashSet<>();
        Set<String> locationIds = new HashSet<>();
        collect(tree, deviceIds, locationIds);
        if (
            deviceIds.size() > MAX_RESOURCES_PER_KIND || locationIds.size() > MAX_RESOURCES_PER_KIND
        ) {
            throw new DashboardFailure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Definition exceeds " + MAX_RESOURCES_PER_KIND + " resource bindings",
                "binding"
            );
        }
        var devices = ownership.readableDevices(authorization, uuids(deviceIds), actor);
        var locations = ownership.readableLocations(authorization, uuids(locationIds), actor);
        deviceIds.removeIf(id -> devices.contains(UUID.fromString(id)));
        locationIds.removeIf(id -> locations.contains(UUID.fromString(id)));
        Set<String> denied = new HashSet<>(deviceIds);
        denied.addAll(locationIds);
        return denied;
    }

    private static Set<UUID> uuids(Set<String> ids) {
        return ids.stream().map(UUID::fromString).collect(Collectors.toSet());
    }

    private void collect(JsonNode node, Set<String> devices, Set<String> locations) {
        if (node == null) {
            return;
        }
        if (node.isObject()) {
            node.fields().forEachRemaining(entry -> {
                String normalized = entry
                    .getKey()
                    .toLowerCase(Locale.ROOT)
                    .replaceAll("[^a-z0-9]", "");
                Set<String> target = switch (normalized) {
                    case "deviceid", "deviceids" -> devices;
                    case "locationid", "locationids" -> locations;
                    default -> null;
                };
                if (target != null && !entry.getValue().isNull()) {
                    if (entry.getValue().isArray()) {
                        entry.getValue().forEach(value -> target.add(value.asText()));
                    } else {
                        target.add(entry.getValue().asText());
                    }
                }
                if (
                    (normalized.equals("url") || normalized.equals("href")) &&
                    entry.getValue().isTextual() &&
                    entry.getValue().asText().startsWith("/devices/")
                ) {
                    String id = entry.getValue().asText().substring("/devices/".length());
                    try {
                        devices.add(UUID.fromString(id).toString());
                    } catch (IllegalArgumentException exception) {
                        throw new DashboardFailure(
                            DashboardFailureCode.VALIDATION_ERROR,
                            "Device navigation requires a canonical UUID",
                            "navigation"
                        );
                    }
                }
                collect(entry.getValue(), devices, locations);
            });
        } else if (node.isArray()) {
            node.forEach(value -> collect(value, devices, locations));
        }
    }

    private boolean containsDenied(JsonNode node, Set<String> denied) {
        if (node == null) {
            return false;
        }
        if (node.isTextual()) {
            return (
                denied.contains(node.asText()) ||
                denied.stream().anyMatch(id -> node.asText().endsWith("/" + id))
            );
        }
        for (JsonNode child : node) {
            if (containsDenied(child, denied)) {
                return true;
            }
        }
        return false;
    }

    private void clearDenied(JsonNode node, Set<String> denied) {
        if (node == null) {
            return;
        }
        if (node.isObject()) {
            ObjectNode object = (ObjectNode) node;
            var fields = new ArrayList<String>();
            object.fieldNames().forEachRemaining(fields::add);
            for (String field : fields) {
                JsonNode value = object.get(field);
                if (containsDenied(value, denied)) {
                    object.remove(field);
                    object.put("bindingState", "UNBOUND");
                }
            }
        } else if (node.isArray()) {
            node.forEach(child -> clearDenied(child, denied));
        }
    }
}
