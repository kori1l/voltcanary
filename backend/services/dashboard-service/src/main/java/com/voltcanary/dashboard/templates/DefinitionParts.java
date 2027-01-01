package com.voltcanary.dashboard.templates;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.business.dashboard.DashboardScopeMode;
import com.voltcanary.dashboard.contract.QueryTypes.TimeMode;
import com.voltcanary.dashboard.domain.CapabilityPeriod;
import com.voltcanary.dashboard.port.TemplateDeviceCatalogue;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** JSON fragments that every generated definition contains. */
@RequiredArgsConstructor
final class DefinitionParts {

    private static final String UTC = "UTC";

    private final ObjectMapper mapper;

    ObjectNode scope(List<UUID> ids) {
        ObjectNode scope = mapper.createObjectNode().put("mode", DashboardScopeMode.FIXED.name());
        scope.set("deviceIds", mapper.valueToTree(ids));
        return scope;
    }

    ObjectNode time(CapabilityPeriod period) {
        return mapper
            .createObjectNode()
            .put("mode", TimeMode.RELATIVE.name())
            .put("preset", period.name())
            .put("timezone", UTC);
    }

    ObjectNode context(List<UUID> ids, CapabilityPeriod period) {
        ObjectNode context = mapper.createObjectNode();
        context.set("scope", scope(ids));
        context.set("time", time(period));
        return context;
    }

    JsonNode layouts(List<DashboardTemplateLayout.Panel> panels) {
        return mapper.valueToTree(new DashboardTemplateLayout().place(panels));
    }

    /** Names that the caller shows next to the prepared definition. */
    static List<Map<String, Object>> labels(Collection<TemplateDeviceCatalogue.Device> devices) {
        return devices
            .stream()
            .map(device ->
                Map.<String, Object>of(
                    "id",
                    device.id(),
                    "name",
                    device.name(),
                    "type",
                    device.type(),
                    // The definition stores external source IDs; callers authorize sources by UUID.
                    "sources",
                    device.sources()
                )
            )
            .toList();
    }
}
