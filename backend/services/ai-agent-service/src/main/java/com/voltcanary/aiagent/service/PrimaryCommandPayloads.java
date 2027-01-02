package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.json.StableOrder;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.port.DeviceIntegration;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.common.events.device.DeviceStatus;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Checks and completes the payload of each command that is not a dashboard. */
@RequiredArgsConstructor
public final class PrimaryCommandPayloads {

    private final PrimaryDeviceReviewGuard deviceReviewGuard;
    private final PrimaryDeviceReads devices;
    private final AlertCommandReviews alerts;

    /** Everything a review needs besides the action itself; the target is set for a checked HSL vehicle. */
    record Admitted(
        Map<String, Object> payload,
        String reviewText,
        AuthorizedPlanningContext.Prepared context,
        Optional<HslReviewTarget> target
    ) {}

    Admitted admit(
        PrimaryCommandPreparation.Submission submission,
        AgentTool tool,
        Map<String, Object> payload
    ) {
        if (tool == AgentTool.OPEN_TELEMETRY_WINDOW) {
            TelemetryWindowMetrics.requirePrepared(
                submission.command().payload(),
                submission.context().context()
            );
        }
        if (
            tool == AgentTool.READ_LATEST_TELEMETRY || tool == AgentTool.EXPLAIN_TELEMETRY_INTERVAL
        ) {
            TelemetryWindowMetrics.requireLatestPrepared(
                submission.command().payload(),
                submission.context().context()
            );
        }
        String text = AssistantMessages.REVIEW_THE_PREPARED_ACTION.text();
        return switch (tool) {
            case CREATE_DEVICE -> device(submission, payload, text);
            case
                CREATE_ALERT_RULE,
                TEST_ALERT_RULE,
                UPDATE_ALERT_RULE,
                ACKNOWLEDGE_ALERT,
                RESOLVE_ALERT -> alerts.admit(submission, tool, payload);
            case CREATE_SIMULATOR_CONFIG -> simulator(submission, payload, text);
            case CREATE_DEMO_DEVICE -> new Admitted(
                demoPayload(payload),
                AssistantMessages.DEMO_DEVICE_REVIEW.text(),
                submission.context(),
                Optional.empty()
            );
            default -> new Admitted(payload, text, submission.context(), Optional.empty());
        };
    }

    private Admitted device(
        PrimaryCommandPreparation.Submission submission,
        Map<String, Object> payload,
        String text
    ) {
        var context = submission.context();
        var device = new PrimaryDeviceProposal(payload, context.refs()).reviewPayload(
            (String) context.context().get("locationId")
        );
        var target = deviceReviewGuard.checkDevice(
            submission.input(),
            submission.step(),
            payload,
            device,
            submission.session()
        );
        return new Admitted(device, text, context, target);
    }

    private Admitted simulator(
        PrimaryCommandPreparation.Submission submission,
        Map<String, Object> payload,
        String text
    ) {
        String deviceId = sourceDevice(
            submission.input().resolvedInputs().get("deviceId"),
            submission.command().payload().path("deviceId")
        );
        var context = retainSimulatorSource(
            submission.context(),
            deviceId,
            submission.input().resolvedInputs().get("dataSourceId"),
            submission.command().payload().path("dataSourceId")
        );
        var source = context.refs().getLast();
        var actual = devices.source(
            UUID.fromString(deviceId),
            UUID.fromString(source.resourceId()),
            submission.session().authorization()
        );
        if (!source.resourceId().equals(actual.path("id").asText())) {
            throw IntentPlans.reject("SIMULATOR_SOURCE_UNAVAILABLE");
        }
        return new Admitted(
            simulatorPayload(payload, actual.path("externalId").asText()),
            text,
            context,
            Optional.empty()
        );
    }

    /** A new source is prepared only for an active vehicle of this account. */
    AuthorizedPlanningContext.Prepared admitSource(
        PrimaryCommandPreparation.Submission submission,
        AuthorizedPlanningContext.Prepared context,
        Map<String, Object> payload
    ) {
        deviceReviewGuard.checkSource(
            submission.input(),
            submission.step(),
            payload,
            submission.session()
        );
        String deviceId = sourceDevice(
            submission.input().resolvedInputs().get("deviceId"),
            submission.command().payload().path("deviceId")
        );
        var device = devices.device(
            UUID.fromString(deviceId),
            submission.session().authorization()
        );
        if (
            !deviceId.equals(device.path("id").asText()) ||
            !DeviceIntegration.VEHICLE_TYPE.equals(device.path("type").asText()) ||
            !DeviceStatus.ACTIVE.name().equals(device.path("status").asText())
        ) {
            throw IntentPlans.reject("SOURCE_DEVICE_INCOMPATIBLE");
        }
        return retainSourceDevice(context, deviceId);
    }

    /** The review names the template that will run, so nothing is chosen after approval. */
    static Map<String, Object> demoPayload(Map<String, Object> proposed) {
        var reviewed = StableOrder.copy(proposed);
        reviewed.put(
            "profile",
            DemoTemplate.choose(proposed.get("profile"), proposed.get("type")).name()
        );
        reviewed.put("startImmediately", !Boolean.FALSE.equals(proposed.get("startImmediately")));
        return reviewed;
    }

    static Map<String, Object> simulatorPayload(Map<String, Object> payload, String externalId) {
        if (externalId.isBlank()) {
            throw IntentPlans.reject("SIMULATOR_SOURCE_UNAVAILABLE");
        }
        Object proposed = payload.get("sourceId");
        if (proposed != null && !externalId.equals(proposed)) {
            throw IntentPlans.reject("SIMULATOR_EXTERNAL_ID_CHANGED");
        }
        var reviewed = new LinkedHashMap<>(payload);
        reviewed.values().removeIf(Objects::isNull);
        reviewed.put("sourceId", externalId);
        return Map.copyOf(reviewed);
    }

    static String sourceDevice(JsonNode boundDevice, JsonNode proposedDevice) {
        String deviceId = UUID.fromString(proposedDevice.asText()).toString();
        if (
            boundDevice != null &&
            !deviceId.equals(UUID.fromString(boundDevice.asText()).toString())
        ) {
            throw IntentPlans.reject("SOURCE_DEVICE_BINDING_CHANGED");
        }
        return deviceId;
    }

    static AuthorizedPlanningContext.Prepared retainSourceDevice(
        AuthorizedPlanningContext.Prepared context,
        String deviceId
    ) {
        var refs = new ArrayList<>(context.refs());
        if (
            refs
                .stream()
                .noneMatch(
                    ref ->
                        ref.kind() == PlanningResourceKind.DEVICE &&
                        deviceId.equals(ref.resourceId())
                )
        ) {
            refs.add(
                new AuthorizedPlanningContext.ResourceRef(
                    UUID.randomUUID().toString(),
                    PlanningResourceKind.DEVICE,
                    deviceId,
                    Map.of()
                )
            );
        }
        return new AuthorizedPlanningContext.Prepared(
            context.scope(),
            context.context(),
            List.copyOf(refs)
        );
    }

    static AuthorizedPlanningContext.Prepared retainSimulatorSource(
        AuthorizedPlanningContext.Prepared context,
        String deviceId,
        JsonNode boundSource,
        JsonNode proposedSource
    ) {
        String sourceId = UUID.fromString(proposedSource.asText()).toString();
        if (
            boundSource != null &&
            !sourceId.equals(UUID.fromString(boundSource.asText()).toString())
        ) {
            throw IntentPlans.reject("SIMULATOR_SOURCE_BINDING_CHANGED");
        }
        var refs = new ArrayList<>(context.refs());
        refs.add(
            new AuthorizedPlanningContext.ResourceRef(
                UUID.randomUUID().toString(),
                PlanningResourceKind.SOURCE,
                sourceId,
                Map.of("deviceId", deviceId)
            )
        );
        return new AuthorizedPlanningContext.Prepared(
            context.scope(),
            context.context(),
            List.copyOf(refs)
        );
    }
}
