package com.voltcanary.aiagent;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.adapter.PrimaryModelTransport;
import com.voltcanary.aiagent.adapter.PrimaryPlannerProjection;
import com.voltcanary.aiagent.domain.AiModelConfig;
import com.voltcanary.aiagent.llm.adapter.AiResolvedModel;
import com.voltcanary.aiagent.orchestration.contract.ModelOutputMode;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected;
import java.util.List;
import org.junit.jupiter.api.Test;

class DashboardPlannerAvailabilityTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final ProtocolValidator validator = new ProtocolValidator(mapper);

    @Test
    void selectedOwnerLifecycleScopesBothProviderWiresWithoutBlockingOtherWorkflows() throws Exception {
        for (var required : List.of("UPDATE_DASHBOARD_DRAFT", "REFINE_DASHBOARD_REVIEW")) {
            String incompatible = required.equals("UPDATE_DASHBOARD_DRAFT")
                ? "REFINE_DASHBOARD_REVIEW"
                : "UPDATE_DASHBOARD_DRAFT";
            var request = request(required, List.of("CREATE_DASHBOARD", incompatible));
            var projection = new PrimaryPlannerProjection(
                mapper,
                request,
                validator.projection("plannerResponse")
            );
            var available = projection.request().path("catalogue").findValuesAsText("intentId");
            assertTrue(available.containsAll(List.of(required, "READ_LATEST_TELEMETRY")));
            assertFalse(available.contains(incompatible));
            assertFalse(available.contains("CREATE_DASHBOARD"));
            var rejected = assertThrows(ModelProposalRejected.class, () ->
                projection.normalize(response(incompatible), validator)
            );
            assertTrue(rejected.diagnostic().contains("PLANNER_INTENT_UNAVAILABLE_FOR_SUBJECT"));
            assertTrue(rejected.diagnostic().contains("requiredIntent is " + required));
            var config = new AiModelConfig();
            config.setModelId("fixture");
            var transport = new PrimaryModelTransport(
                mapper,
                new AiResolvedModel(null, config, "fixture"),
                null,
                null
            );
            for (var mode : List.of(ModelOutputMode.STRICT_JSON, ModelOutputMode.NATIVE_TOOLS)) {
                var body = mapper.readTree(
                    transport.serialize(request, validator.projection("plannerResponse"), mode)
                );
                var schema = body.at(
                    mode == ModelOutputMode.STRICT_JSON
                        ? "/text/format/schema"
                        : "/tools/0/parameters"
                );
                for (var forbidden : List.of(incompatible, "CREATE_DASHBOARD")) {
                    var envelope = mapper.createObjectNode().set("proposal", response(forbidden));
                    assertThrows(ProtocolValidator.RegisteredViolation.class, () ->
                        validator.validateRegistered(schema, envelope)
                    );
                }
                for (var allowed : List.of(required, "READ_LATEST_TELEMETRY")) {
                    var envelope = mapper.createObjectNode().set("proposal", response(allowed));
                    assertDoesNotThrow(() -> validator.validateRegistered(schema, envelope));
                }
            }
        }
    }

    @Test
    void ambientReviewDoesNotForbidNewCreationWhenTheOwnerDidNotExcludeIt() throws Exception {
        var request = request("REFINE_DASHBOARD_REVIEW", List.of("UPDATE_DASHBOARD_DRAFT"));
        request.withObject("/resourceChoices/0/properties").put("explicitBase", false);
        var projection = new PrimaryPlannerProjection(
            mapper,
            request,
            validator.projection("plannerResponse")
        );
        assertTrue(
            projection
                .request()
                .path("catalogue")
                .findValuesAsText("intentId")
                .contains("CREATE_DASHBOARD")
        );
        assertDoesNotThrow(() -> projection.normalize(response("CREATE_DASHBOARD"), validator));
    }

    private ObjectNode request(String required, List<String> unavailable) {
        var request = mapper
            .createObjectNode()
            .put("kind", "planner.request")
            .put("messageId", "ebf0078a-49f3-41c6-9bd5-fb9c35f0d779")
            .put("message", "Change the selected dashboard");
        request.putObject("planSummary").putArray("steps");
        var catalogue = request.putArray("catalogue");
        for (var intent : List.of(
            "CREATE_DASHBOARD",
            "UPDATE_DASHBOARD_DRAFT",
            "REFINE_DASHBOARD_REVIEW",
            "READ_LATEST_TELEMETRY"
        )) {
            catalogue.addObject().put("intentId", intent).putArray("inputKeys");
        }
        var properties = request
            .putArray("resourceChoices")
            .addObject()
            .put("ref", "review")
            .put("kind", "dashboard-review")
            .put("label", "Selected dashboard")
            .putObject("properties");
        properties
            .put("reviewId", "review")
            .put("requiredIntent", required)
            .put("explicitBase", true);
        properties.set("unavailableIntents", mapper.valueToTree(unavailable));
        request.putObject("dialogue").putObject("focus").put("reviewId", "review");
        return request;
    }

    private JsonNode response(String intent) {
        var response = mapper
            .createObjectNode()
            .put("version", "assistant-v2")
            .put("kind", "planner.response")
            .put("decision", "PLAN")
            .put("explanation", "Dispatch the available workflow");
        response.putNull("targetStepId").putNull("question");
        response.putArray("supersedesStepIds");
        response.putArray("supersedesGoalIds");
        response
            .putArray("proposedGoals")
            .addObject()
            .put("goalId", "g1")
            .put("text", "Make the requested change");
        var step = response
            .putArray("steps")
            .addObject()
            .put("stepId", "change")
            .put("intentId", intent);
        step.putArray("dependsOn");
        step.putArray("inputs");
        step.putArray("goalIds").add("g1");
        return response;
    }
}
