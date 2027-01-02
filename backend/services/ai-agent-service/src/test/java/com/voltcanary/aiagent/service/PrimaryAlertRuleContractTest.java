package com.voltcanary.aiagent.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.TextNode;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.StepPreparationFailure;
import com.voltcanary.common.web.JacksonRestClients;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;

class PrimaryAlertRuleContractTest {

    @Test
    void selectedVclSourceCannotFallBackToAnUnboundLegacyRule() {
        var selection = new ObjectMapper().createArrayNode();
        selection.addObject().put("field", "deviceId").put("ref", UUID.randomUUID().toString());
        AlertCommandReviews.requireLegacyRuleSourceCompatibility(selection);
        selection
            .addObject()
            .put("field", "sourceBinding")
            .put("ref", UUID.randomUUID() + ":2");
        var failure = assertThrows(StepPreparationFailure.class, () ->
            AlertCommandReviews.requireLegacyRuleSourceCompatibility(selection)
        );
        assertEquals("VCL_SOURCE_RULE_EXECUTION_UNAVAILABLE", failure.diagnostic().code());
        assertEquals(false, failure.diagnostic().retriable());
    }

    @Test
    void reviewedRuleSendsOwnerConditionAndDeviceScope() {
        var builder = JacksonRestClients.builder().baseUrl("http://alerts");
        var server = MockRestServiceServer.bindTo(builder).build();
        String deviceId = UUID.randomUUID().toString();
        String ruleId = UUID.randomUUID().toString();
        var parameters = AlertCommandReviews.alertRulePayload(
            Map.of(
                "deviceId",
                deviceId,
                "name",
                "High power",
                "metric",
                "activePowerW",
                "ruleType",
                "THRESHOLD",
                "conditionType",
                "ABOVE_THRESHOLD",
                "threshold",
                100
            )
        );
        var action = new AgentAction(
            UUID.randomUUID(),
            AgentTool.CREATE_ALERT_RULE,
            "Create",
            "Review",
            true,
            parameters
        );
        server
            .expect(requestTo("http://alerts/alert-rules"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("Authorization", "Bearer fixture"))
            .andExpect(header("Idempotency-Key", "reviewed-rule"))
            .andExpect(
                content().json(
                    """
                    {"name":"High power","metric":"activePowerW","ruleType":"THRESHOLD",
                     "conditionType":"ABOVE_THRESHOLD","threshold":100,"scopeType":"DEVICE","scopeId":"%s"}
                    """.formatted(deviceId),
                    true
                )
            )
            .andRespond(withSuccess("{\"id\":\"" + ruleId + "\"}", MediaType.APPLICATION_JSON));
        server
            .expect(requestTo("http://alerts/alert-rules/" + ruleId))
            .andExpect(method(HttpMethod.GET))
            .andRespond(
                withSuccess(
                    "{\"id\":\"" + ruleId + "\",\"threshold\":100}",
                    MediaType.APPLICATION_JSON
                )
            );
        var result = new LegacyAlertOperations(builder.build()).createAlertRule(
            action,
            "Bearer fixture",
            "reviewed-rule"
        );
        assertEquals(ruleId, result.get("ruleId"));
        assertEquals(Map.of("id", ruleId, "threshold", 100), result.get("rule"));
        server.verify();
    }

    @Test
    void rejectsChangingTheRuleSelectedByThePlan() {
        var selected = TextNode.valueOf(UUID.randomUUID().toString());
        AlertCommandReviews.requireRuleBinding(selected, selected);
        var error = assertThrows(IntentPlans.Rejected.class, () ->
            AlertCommandReviews.requireRuleBinding(
                selected,
                TextNode.valueOf(UUID.randomUUID().toString())
            )
        );
        assertEquals("RULE_BINDING_CHANGED", error.getMessage());
    }
}
