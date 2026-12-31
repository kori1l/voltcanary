package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts.Session;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Resources the planner may refer to: a named dashboard, the selected devices and the selected review. */
@RequiredArgsConstructor
public final class PrimaryPlannerChoices {

    private static final int MAX_RESOURCE_LABEL_CHARACTERS = 255;

    private final ObjectMapper mapper;
    private final PrimaryTurnInputs turn;
    private final AuthorizedPlanningContext authority;
    private final PrimaryDeviceReads devices;
    private final DashboardDraftTarget draftTarget;

    List<AssistantProtocol.Choice> choices(IntentPlans.ModelInput input, Session session) {
        var selected = turn.selectedDevices(input, session);
        var result = new ArrayList<AssistantProtocol.Choice>();
        authority
            .dashboardLookup(input.currentMessage().text(), session.authorization())
            .ifPresent(lookup -> result.add(lookup.evidence(mapper)));
        for (String id : selected) {
            result.add(deviceChoice(id, session));
        }
        var base = turn.base(input, session);
        if (base != null && base.plan().actions().size() == DashboardReviewPolicy.ACTION_COUNT) {
            var action = base.plan().actions().getFirst();
            if (
                List.of(AgentTool.CREATE_DASHBOARD, AgentTool.UPDATE_DASHBOARD_DRAFT).contains(
                    action.tool()
                )
            ) {
                result.add(reviewChoice(input, session, base, action));
            }
        }
        return List.copyOf(result);
    }

    private AssistantProtocol.Choice deviceChoice(String id, Session session) {
        var device = devices.device(UUID.fromString(id), session.authorization());
        var properties = mapper
            .createObjectNode()
            .put("deviceId", id)
            .put("selection", "UI_CONTEXT");
        String name = device.path("name").asText(id);
        if (name.length() > MAX_RESOURCE_LABEL_CHARACTERS) {
            throw IntentPlans.reject("RESOURCE_LABEL_EXCEEDS_LIMIT");
        }
        return new AssistantProtocol.Choice(id, "device", name, properties);
    }

    private AssistantProtocol.Choice reviewChoice(
        IntentPlans.ModelInput input,
        Session session,
        PlanStore.Stored base,
        AgentAction action
    ) {
        String dashboardName = mapper
            .valueToTree(action.parameters())
            .at("/definition/name")
            .asText();
        var properties = mapper
            .createObjectNode()
            .put("reviewId", base.plan().id().toString())
            .put("reviewStatus", base.status().name())
            .put("resourceType", "DASHBOARD")
            .put("name", dashboardName);
        properties.put(
            "explicitBase",
            base
                .plan()
                .id()
                .toString()
                .equals(turn.submitted(input, session).path("selectedReviewId").asText())
        );
        describeEdit(properties, base, action.tool(), session);
        return new AssistantProtocol.Choice(
            base.plan().id().toString(),
            "dashboard-review",
            dashboardName.isBlank() ? "Selected dashboard review" : dashboardName,
            properties
        );
    }

    /** An executed review continues as a draft update; one that was not executed is refined. */
    private void describeEdit(
        ObjectNode properties,
        PlanStore.Stored base,
        AgentTool tool,
        Session session
    ) {
        if (
            base.status() == ReviewedPlanStatus.SUCCESS || tool == AgentTool.UPDATE_DASHBOARD_DRAFT
        ) {
            properties.set(
                "draftTarget",
                mapper.valueToTree(draftTarget.load(base, session.authorization()))
            );
            properties.put("requiredIntent", DashboardSkillContract.UPDATE);
            properties.putArray("unavailableIntents").add(DashboardSkillContract.REFINE);
        } else {
            properties.put("requiredIntent", DashboardSkillContract.REFINE);
            properties.putArray("unavailableIntents").add(DashboardSkillContract.UPDATE);
        }
        if (properties.path("explicitBase").asBoolean()) {
            ((ArrayNode) properties.path("unavailableIntents")).add(DashboardSkillContract.CREATE);
        }
    }
}
