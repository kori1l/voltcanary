package com.voltcanary.aiagent.service;

import static com.voltcanary.aiagent.service.AlertFixture.AUTH;
import static com.voltcanary.aiagent.service.AlertFixture.DAY;
import static com.voltcanary.aiagent.service.AlertFixture.FRIDGE;
import static com.voltcanary.aiagent.service.AlertFixture.VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.voltcanary.aiagent.adapter.AlertHttpReads;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.port.AlertReads;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.alert.AlertStatus;
import com.voltcanary.common.web.JacksonRestClients;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

class AlertActionsTest {

    private static final UUID ID = UUID.randomUUID();
    private static final String ALERT = "http://alerts/alerts/" + ID;
    private static final String RULE = "http://alerts/alert-rules/" + ID;
    private static final int OLD_DELAY = 300;
    private static final int NEW_DELAY = 600;

    private final RestClient.Builder builder = JacksonRestClients.builder().baseUrl(
        "http://alerts"
    );
    private final MockRestServiceServer owner = MockRestServiceServer.bindTo(builder).build();
    private final RestClient client = builder.build();
    private final AlertReads reads = new AlertHttpReads(client);
    private final AlertActions actions = new AlertActions(client, reads);

    private static AgentAction action(AgentTool tool, Map<String, Object> parameters) {
        return new AgentAction(UUID.randomUUID(), tool, "Title", "Review", true, parameters);
    }

    private void accepts(String url, HttpMethod method, String body, String response) {
        owner
            .expect(requestTo(url))
            .andExpect(method(method))
            .andExpect(header("Authorization", AUTH))
            .andExpect(content().json(body, true))
            .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
    }

    private void returns(String url, String response) {
        owner
            .expect(requestTo(url))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
    }

    private static String alert(AlertStatus status, String resolvedBy) {
        return """
        {"id":"%s","deviceId":"%s","ruleId":"builtin","title":"Fridge is warm","severity":"HIGH",
         "status":"%s","createdAt":"2027-01-01T10:00:00Z","acknowledgedAt":"2027-01-01T10:05:00Z",
         "resolvedAt":"2027-01-01T10:06:00Z","resolvedBy":%s,"accountId":"%s"}
        """.formatted(ID, FRIDGE, status, resolvedBy, UUID.randomUUID());
    }

    private static String rule(int version, int delay) {
        return """
        {"id":"%s","name":"Warm fridge","version":%d,"notificationChannelIds":["%s"],
         "threshold":8.0,"config":{"autoRecovery":true,"openingDelaySeconds":%d}}
        """.formatted(ID, version, DAY, delay);
    }

    @Test
    void acknowledgementReportsTheStoredState() {
        accepts(ALERT + "/ack", HttpMethod.POST, "{}", "{}");
        returns(ALERT, alert(AlertStatus.ACKNOWLEDGED, "null"));
        assertThat(
            actions.acknowledge(
                action(AgentTool.ACKNOWLEDGE_ALERT, Map.of("alertId", ID.toString())),
                AUTH
            )
        )
            .hasEntrySatisfying("summary", text ->
                assertThat(text.toString()).contains("in work since 2027-01-01T10:05:00Z")
            )
            .containsEntry("route", "/alerts?alertId=" + ID);
        owner.verify();
    }

    @Test
    void anAlertThatRecoveredBeforeTheConfirmationStaysClosed() {
        accepts(ALERT + "/ack", HttpMethod.POST, "{}", "{}");
        returns(ALERT, alert(AlertStatus.RESOLVED, "null"));
        assertThat(
            actions
                .acknowledge(
                    action(AgentTool.ACKNOWLEDGE_ALERT, Map.of("alertId", ID.toString())),
                    AUTH
                )
                .get("summary")
                .toString()
        ).contains("had already closed", "nothing was changed");
    }

    @Test
    void closingSendsTheReasonOfTheUser() {
        accepts(ALERT + "/resolve", HttpMethod.POST, "{\"reason\":\"door was open\"}", "{}");
        returns(ALERT, alert(AlertStatus.RESOLVED, "\"" + UUID.randomUUID() + "\""));
        assertThat(
            actions
                .resolve(
                    action(
                        AgentTool.RESOLVE_ALERT,
                        Map.of("alertId", ID.toString(), "reason", "door was open")
                    ),
                    AUTH
                )
                .get("summary")
                .toString()
        ).contains("was closed at 2027-01-01T10:06:00Z");
    }

    @Test
    void anUnreadableResultAfterTheWriteIsUnknownAndNotAFailure() {
        accepts(ALERT + "/ack", HttpMethod.POST, "{}", "{}");
        owner.expect(requestTo(ALERT)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        var action = action(AgentTool.ACKNOWLEDGE_ALERT, Map.of("alertId", ID.toString()));
        var response = new ActionExecutionBoundary().run(action, new HashMap<>(), () ->
            actions.acknowledge(action, AUTH)
        );
        assertThat(response.status()).isEqualTo(ActionExecutionStatus.UNKNOWN);
    }

    private static AgentAction longerDelay() {
        return action(
            AgentTool.UPDATE_ALERT_RULE,
            Map.of(
                "ruleId",
                ID.toString(),
                "expectedVersion",
                VERSION,
                "config",
                Map.of("autoRecovery", true, "openingDelaySeconds", NEW_DELAY)
            )
        );
    }

    @Test
    void aRuleChangeSendsOnlyReviewedValuesWithTheirVersion() {
        accepts(
            RULE,
            HttpMethod.PUT,
            "{\"expectedVersion\":3,\"config\":{\"autoRecovery\":true,\"openingDelaySeconds\":600}}",
            "{}"
        );
        returns(RULE, rule(VERSION + 1, NEW_DELAY));
        assertThat(actions.updateRule(longerDelay(), AUTH).get("summary").toString()).contains(
            "“Warm fridge” was changed"
        );
        owner.verify();
    }

    @Test
    void repeatingAnAppliedChangeSucceedsWithoutASecondOne() {
        owner.expect(requestTo(RULE)).andRespond(withStatus(HttpStatus.CONFLICT));
        returns(RULE, rule(VERSION + 1, NEW_DELAY));
        returns(RULE, rule(VERSION + 1, NEW_DELAY));
        assertThat(actions.updateRule(longerDelay(), AUTH)).containsKey("rule");
        owner.verify();
    }

    @Test
    void aForeignEditIsKeptAndTheStepFails() {
        owner.expect(requestTo(RULE)).andRespond(withStatus(HttpStatus.CONFLICT));
        returns(RULE, rule(VERSION + 1, OLD_DELAY));
        var response = new ActionExecutionBoundary().run(longerDelay(), new HashMap<>(), () ->
            actions.updateRule(longerDelay(), AUTH)
        );
        assertThat(response.status()).isEqualTo(ActionExecutionStatus.FAILED);
        owner.verify();
    }

    @Test
    void listsAreNarrowedByTheOwner() {
        owner
            .expect(
                requestTo(
                    "http://alerts/alerts/page?size=10&deviceId=" +
                        FRIDGE +
                        "&status=OPEN&severity=HIGH&from=2027-01-01T10:00:00Z"
                )
            )
            .andRespond(
                withSuccess(
                    "{\"content\":[" + alert(AlertStatus.OPEN, "null") + "],\"totalElements\":7}",
                    MediaType.APPLICATION_JSON
                )
            );
        var page = reads.alerts(
            new AlertReads.Filter(
                FRIDGE,
                null,
                AlertStatus.OPEN,
                AlertSeverity.HIGH,
                AlertFixture.OPENED,
                null
            ),
            10,
            AUTH
        );
        assertThat(page.totalElements()).isEqualTo(7);
        assertThat(page.content().getFirst().title()).isEqualTo("Fridge is warm");
    }

    private void refuses(String url, HttpMethod method) {
        owner
            .expect(requestTo(url))
            .andExpect(method(method))
            .andExpect(header("Authorization", AUTH))
            .andRespond(withStatus(HttpStatus.FORBIDDEN));
    }

    /** One refused request ends the action: nothing is read, repeated or reported as done. */
    @Test
    void aRefusalOfTheOwnerStopsEveryAction() {
        var alert = Map.<String, Object>of("alertId", ID.toString());
        refuses(ALERT + "/ack", HttpMethod.POST);
        refuses(ALERT + "/resolve", HttpMethod.POST);
        refuses(RULE, HttpMethod.PUT);
        assertThatExceptionOfType(HttpClientErrorException.Forbidden.class).isThrownBy(() ->
            actions.acknowledge(action(AgentTool.ACKNOWLEDGE_ALERT, alert), AUTH)
        );
        assertThatExceptionOfType(HttpClientErrorException.Forbidden.class).isThrownBy(() ->
            actions.resolve(action(AgentTool.RESOLVE_ALERT, alert), AUTH)
        );
        assertThatExceptionOfType(HttpClientErrorException.Forbidden.class).isThrownBy(() ->
            actions.updateRule(
                action(
                    AgentTool.UPDATE_ALERT_RULE,
                    Map.of("ruleId", ID.toString(), "expectedVersion", VERSION, "enabled", false)
                ),
                AUTH
            )
        );
        owner.verify();
    }

    @Test
    void aRefusedReadGivesNoAlert() {
        refuses(ALERT, HttpMethod.GET);
        assertThatExceptionOfType(ApplicationFailure.class).isThrownBy(() -> reads.alert(ID, AUTH));
        owner.verify();
    }
}
