package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Wire field that names the retained goals one operation serves. It belongs to the model proposal only:
 * the server removes it before the operation compiler, whose records stay unchanged.
 */
public final class DashboardOperationGoals {

    public static final String FIELD = "goalIds";
    private static final int MAX_GOAL_ID_CHARACTERS = 40;
    private static final String OPERATION_VARIANTS = "/properties/operations/items/anyOf";
    private static final String OPERATIONS = "operations";
    private static final String OPERATION_ID = "id";
    private static final String GUIDANCE =
        "Goals from context.goals that this operation serves. Every listed goal needs at least one operation. " +
        "Name a goal only where the operation carries out its request. " +
        "For a goal that asks to leave something unchanged, name it on the operation it accompanies. " +
        "In a new dashboard the goals of rename_dashboard also cover dashboardPeriod.";

    private DashboardOperationGoals() {}

    /** The registered command admits the field; the step context decides whether it is required. */
    static void allow(ObjectMapper mapper, JsonNode schema) {
        var item = mapper
            .createObjectNode()
            .put("type", "string")
            .put("minLength", 1)
            .put("maxLength", MAX_GOAL_ID_CHARACTERS);
        for (var variant : schema.at(OPERATION_VARIANTS)) {
            field(mapper, variant, item);
        }
    }

    /** Before the step context is loaded nothing says whether references are needed. */
    public static void withdraw(JsonNode schema) {
        for (var variant : schema.at(OPERATION_VARIANTS)) {
            ((ObjectNode) variant.path("properties")).remove(FIELD);
        }
    }

    static void require(ObjectMapper mapper, JsonNode schema, List<AssistantProtocol.Goal> open) {
        var item = mapper.createObjectNode().put("type", "string");
        var ids = item.putArray("enum");
        open.forEach(goal -> ids.add(goal.goalId()));
        for (var variant : schema.at(OPERATION_VARIANTS)) {
            field(mapper, variant, item);
            ((ObjectNode) variant).withArray("required").add(FIELD);
        }
    }

    private static void field(ObjectMapper mapper, JsonNode variant, ObjectNode item) {
        var goals = mapper
            .createObjectNode()
            .put("type", "array")
            .put("minItems", 1)
            .put("maxItems", AssistantProtocol.MAX_PLAN_GOALS)
            .put("description", GUIDANCE);
        goals.set("items", item);
        ((ObjectNode) variant.path("properties")).set(FIELD, goals);
    }

    /** Goals by operation ID. An operation without the field serves the implied goals. */
    static Map<String, Set<String>> read(JsonNode payload, DashboardGoalScope scope) {
        var result = new HashMap<String, Set<String>>();
        for (var operation : payload.path(OPERATIONS)) {
            var named = new HashSet<String>();
            operation.path(FIELD).forEach(goal -> named.add(goal.asText()));
            result.put(
                operation.path(OPERATION_ID).asText(),
                named.isEmpty() ? scope.implied() : Set.copyOf(named)
            );
        }
        return result;
    }

    static JsonNode strip(JsonNode payload) {
        var result = payload.deepCopy();
        for (var operation : result.path(OPERATIONS)) {
            if (operation instanceof ObjectNode fields) {
                fields.remove(FIELD);
            }
        }
        return result;
    }
}
