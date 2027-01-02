package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.i18n.AlertMessages;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts.Session;
import com.voltcanary.aiagent.orchestration.plan.StepPreparationFailure;
import com.voltcanary.aiagent.port.AlertDestinationReads;
import com.voltcanary.aiagent.port.AlertReads;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.aiagent.port.PrimaryTelemetryReads;
import com.voltcanary.aiagent.service.PrimaryCommandPayloads.Admitted;
import com.voltcanary.common.events.alert.AlertRuleScopeType;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Checks an alert or rule command against its owner and writes the text the user confirms. */
@RequiredArgsConstructor
public final class AlertCommandReviews {

    /** The owner returns the total with any page, and the alerts themselves are not needed. */
    private static final int COUNT_ONLY = 1;

    private final PrimaryTurnInputs turn;
    private final PrimaryDeviceReads devices;
    private final PrimaryTelemetryReads telemetry;
    private final AlertDestinationReads destinations;
    private final AlertReads alerts;

    Admitted admit(
        PrimaryCommandPreparation.Submission submission,
        AgentTool tool,
        Map<String, Object> payload
    ) {
        return switch (tool) {
            case UPDATE_ALERT_RULE -> ruleChange(submission, payload);
            case ACKNOWLEDGE_ALERT, RESOLVE_ALERT -> alertAction(submission, tool, payload);
            default -> alertRule(submission, tool, payload);
        };
    }

    private Admitted alertRule(
        PrimaryCommandPreparation.Submission submission,
        AgentTool tool,
        Map<String, Object> payload
    ) {
        String text = AssistantMessages.REVIEW_THE_PREPARED_ACTION.text();
        var submitted = turn.submitted(submission.input(), submission.session());
        requireLegacyRuleSourceCompatibility(submitted.path("selection"));
        if (tool == AgentTool.CREATE_ALERT_RULE) {
            var reviewed = AlertRuleReview.prepare(
                payload,
                ruleFacts(payload, submission.session())
            );
            payload = reviewed.payload();
            text = reviewed.text();
        }
        return new Admitted(
            alertRulePayload(payload),
            text,
            submission.context(),
            Optional.empty()
        );
    }

    private Admitted ruleChange(
        PrimaryCommandPreparation.Submission submission,
        Map<String, Object> payload
    ) {
        requireRuleBinding(
            submission.input().resolvedInputs().get(AlertChoices.RULE_ID),
            submission.command().payload().path(AlertChoices.RULE_ID)
        );
        AlertChoices.require(AgentTool.UPDATE_ALERT_RULE, payload, submission.context().context());
        String authorization = submission.session().authorization();
        var id = UUID.fromString(payload.get(AlertChoices.RULE_ID).toString());
        var rule = alerts.rule(id, authorization);
        var watched = new HashMap<String, Object>();
        if (rule.scopeType() == AlertRuleScopeType.DEVICE) {
            watched.put("deviceId", rule.scopeId());
        }
        long open = 0;
        for (var status : AlertSelection.CURRENT.statuses()) {
            var filter = new AlertReads.Filter(null, id, status, null, null, null);
            open += alerts.alerts(filter, COUNT_ONLY, authorization).totalElements();
        }
        var reviewed = AlertRuleChangeReview.prepare(
            rule,
            payload,
            ruleFacts(watched, submission.session()),
            AlertWording.scope(rule, new AlertDeviceNames(devices, authorization)),
            open
        );
        return new Admitted(
            reviewed.payload(),
            reviewed.text(),
            submission.context(),
            Optional.empty()
        );
    }

    private Admitted alertAction(
        PrimaryCommandPreparation.Submission submission,
        AgentTool tool,
        Map<String, Object> payload
    ) {
        AlertChoices.require(tool, payload, submission.context().context());
        String authorization = submission.session().authorization();
        var id = UUID.fromString(payload.get(AlertChoices.ALERT_ID).toString());
        var alert = alerts.alert(id, authorization);
        String device = new AlertDeviceNames(devices, authorization).name(alert.deviceId());
        var reviewed = new HashMap<>(payload);
        reviewed.values().removeIf(Objects::isNull);
        String text =
            tool == AgentTool.ACKNOWLEDGE_ALERT
                ? AlertActionReview.acknowledge(alert, device)
                : AlertActionReview.resolve(
                      alert,
                      device,
                      reviewed.get(AlertActions.REASON),
                      ruleRecovers(alert, authorization)
                  );
        return new Admitted(Map.copyOf(reviewed), text, submission.context(), Optional.empty());
    }

    /** Only adds a remark to the review, so an unreadable rule leaves the remark out. */
    private boolean ruleRecovers(AlertReads.Alert alert, String authorization) {
        return AlertExplanation.userRule(alert)
            .flatMap(rule -> AlertExplanation.optional(() -> alerts.rule(rule, authorization)))
            .filter(AlertWording::recovers)
            .isPresent();
    }

    private AlertRuleReview.Facts ruleFacts(Map<String, Object> payload, Session session) {
        var channels = AlertRecipients.read(destinations.channels(session.authorization()));
        if (payload.get("deviceId") == null) {
            return new AlertRuleReview.Facts(null, List.of(), channels);
        }
        var device = UUID.fromString(payload.get("deviceId").toString());
        return new AlertRuleReview.Facts(
            devices.device(device, session.authorization()).path("name").asText(),
            TelemetryWindowMetrics.choices(telemetry.metrics(device, session.authorization())),
            channels
        );
    }

    static void requireRuleBinding(JsonNode boundRule, JsonNode proposedRule) {
        if (
            boundRule != null &&
            !UUID.fromString(boundRule.asText()).equals(UUID.fromString(proposedRule.asText()))
        ) {
            throw IntentPlans.reject("RULE_BINDING_CHANGED");
        }
    }

    static Map<String, Object> alertRulePayload(Map<String, Object> payload) {
        var result = new LinkedHashMap<>(payload);
        result.values().removeIf(Objects::isNull);
        Object deviceId = payload.get("deviceId");
        if (deviceId != null) {
            result.put("scopeType", AlertRuleScopeType.DEVICE.name());
            result.put("scopeId", deviceId);
        } else {
            result.put("scopeType", AlertRuleScopeType.FLEET.name());
        }
        return Map.copyOf(result);
    }

    static void requireLegacyRuleSourceCompatibility(JsonNode selection) {
        for (var selected : selection) {
            if ("sourceBinding".equals(selected.path("field").asText())) {
                throw new StepPreparationFailure(
                    new AssistantProtocol.Diagnostic(
                        "RESOURCE",
                        "VCL_SOURCE_RULE_EXECUTION_UNAVAILABLE",
                        AlertMessages.RULE_EXECUTION_IS_UNAVAILABLE_FOR_THE_SELECTED_VCL_BINDING.text(),
                        List.of(),
                        false
                    )
                );
            }
        }
    }
}
