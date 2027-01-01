package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.devicegroup.DeviceGroupSkill;
import com.voltcanary.aiagent.json.StableOrderModule;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.vehicle.VehicleMonitoringSkill;
import java.util.ArrayList;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The model reads the required fields and the properties in one order in each run. */
class SkillSchemaOrderTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new StableOrderModule());

    @Test
    void dashboardOperations() {
        var envelope = mapper.valueToTree(DashboardOperationSchema.envelope());

        assertFields((JsonNode) envelope, "operations", "protocol");
        assertFields(
            mapper.valueToTree(DashboardOperationSchema.response()),
            "actions",
            "clarification",
            "explanation",
            "summary"
        );
        var settings = new ArrayList<JsonNode>();
        for (var parent : ((JsonNode) envelope).findParents("settings")) {
            settings.add(parent.at("/settings/items"));
        }
        assertThat(settings)
            .isNotEmpty()
            .allSatisfy(item -> assertFields(item, "key", "value"));
    }

    @Test
    void deviceCreation() {
        JsonNode response = mapper.valueToTree(DeviceCreationSchema.response(Map.of()));

        assertFields(response, "actions", "clarification", "explanation", "summary");
        assertFields(
            response.at("/properties/actions/items"),
            "description",
            "parameters",
            "title",
            "tool"
        );
        assertFields(
            response.at("/properties/actions/items/properties/parameters"),
            "name",
            "type",
            "deviceTypeRef",
            "locationRef",
            "manufacturer",
            "model"
        );
    }

    @Test
    void deviceGroup() {
        JsonNode command = DeviceGroupSkill.create(mapper, new ProtocolValidator(mapper))
            .schemas()
            .get("CREATE_DEVICE_GROUP:command:1");

        assertFields(command, "columns", "hasHeader", "typeNames", "defaultType", "edits");
        assertFields(command.at("/properties/typeNames/items"), "type", "value");
        assertFields(command.at("/properties/edits/items"), "column", "kind", "row", "value");
    }

    @Test
    void vehicleMonitoring() {
        JsonNode command = VehicleMonitoringSkill.schema(mapper);

        assertFields(
            command,
            "deviceId",
            "expectedRevision",
            "idleMinutes",
            "sourceId",
            "speedLimitKmh",
            "zoneEdits"
        );
        assertFields(
            command.at("/properties/zoneEdits/items"),
            "op",
            "zoneId",
            "name",
            "latitude",
            "longitude",
            "radiusMetres"
        );
    }

    private static void assertFields(JsonNode schema, String... expected) {
        assertThat(schema.path("required")).extracting(JsonNode::asText).containsExactly(expected);
        assertThat(schema.path("properties").fieldNames()).toIterable().containsExactly(expected);
    }
}
