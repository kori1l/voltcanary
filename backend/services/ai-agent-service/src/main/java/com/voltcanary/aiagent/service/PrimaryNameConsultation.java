package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.collaboration.CollaborationStore;
import com.voltcanary.aiagent.orchestration.collaboration.ConsultationWorker;
import com.voltcanary.aiagent.orchestration.collaboration.NameConsultation;
import com.voltcanary.aiagent.orchestration.collaboration.Requirements;
import com.voltcanary.aiagent.orchestration.context.ContextLoading;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.ContextCompleteness;
import com.voltcanary.aiagent.orchestration.contract.ModelCallPhase;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.plan.IntentOrchestration;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.orchestration.routing.ModelRouting;
import com.voltcanary.aiagent.orchestration.routing.RoutedModelCalls;
import com.voltcanary.aiagent.port.AssistantTraceRecorder;
import java.util.Map;
import java.util.Set;
import java.util.stream.StreamSupport;
import lombok.RequiredArgsConstructor;

/** Runs the name specialist with the route, the ledger and the authority of the current turn. */
@RequiredArgsConstructor
public final class PrimaryNameConsultation {

    private static final int MAX_UI_TARGET_DEVICES = 20;
    private static final int MAX_TARGET_LABEL_CHARACTERS = 255;

    private final CollaborationStore collaboration;
    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final AuthorizedPlanningContext authority;
    private final IntentPlanStore plans;
    private final ContextLoading loading;
    private final PrimaryConsultationWorkers workers;

    OrchestrationPorts.Consultation open(
        IntentOrchestration.Skills skills,
        PrimaryRoutingPolicy routing,
        ModelRouting.Availability availability,
        RoutedModelCalls.WireAdapter transport
    ) {
        return (input, step, session, nameRequested) ->
            new NameConsultation(collaboration, mapper).run(
                input,
                step,
                (root, task) -> evidence(root, session),
                route(input.token(), routing, availability, transport),
                workers::worker,
                validator,
                nameRequested,
                (task, request) -> deviceLabels(input, step, session, skills, request),
                nameWasSelected(input)
            );
    }

    private ConsultationWorker.Evidence evidence(
        IntentPlans.Token root,
        OrchestrationPorts.Session session
    ) {
        if (!root.owner().equals(authority.scope(session.user(), session.authorization()))) {
            throw Requirements.conflict("CONSULTATION_AUTHORITY_CHANGED");
        }
        return new ConsultationWorker.Evidence(
            Map.of(),
            Map.of(),
            Set.of(),
            root.owner().accountId().toString()
        );
    }

    private ConsultationWorker.Route route(
        IntentPlans.Token token,
        PrimaryRoutingPolicy routing,
        ModelRouting.Availability availability,
        RoutedModelCalls.WireAdapter transport
    ) {
        var correlation = new AssistantTraceRecorder.Correlation(
            token.owner(),
            token.conversationId(),
            token.messageId(),
            token.requestId(),
            token.requestId()
        );
        return new ConsultationWorker.Route(
            mapper.valueToTree(routing.policy()),
            routing.selection(ModelCallPhase.CONSULT),
            availability,
            correlation,
            transport
        );
    }

    /** Only the names of the devices leave the loaded context. */
    private JsonNode deviceLabels(
        IntentPlans.ModelInput input,
        String step,
        OrchestrationPorts.Session session,
        IntentOrchestration.Skills skills,
        JsonNode request
    ) {
        if (
            !input.resolvedInputs().containsKey("deviceId") &&
            !input.resolvedInputs().containsKey("deviceIds")
        ) {
            return null;
        }
        var loaded = loading.load(
            input,
            session,
            skills,
            step,
            new AssistantProtocol.LoaderRequest(
                request.path("loaderId").asText(),
                request.path("argumentsSchemaId").asText(),
                request.path("arguments"),
                null
            )
        );
        if (loaded.completeness() != ContextCompleteness.COMPLETE) {
            return null;
        }
        var result = mapper
            .createObjectNode()
            .put("loaderId", loaded.loaderId())
            .put("snapshotId", loaded.snapshotId());
        var labels = result.putArray("deviceLabels");
        var devices = loaded.data().at("/context/dashboardDevices");
        if (!devices.isArray() || devices.isEmpty() || devices.size() > MAX_UI_TARGET_DEVICES) {
            return null;
        }
        for (var device : devices) {
            var label = device.path("name");
            if (label.isTextual() && label.textValue().length() <= MAX_TARGET_LABEL_CHARACTERS) {
                labels.add(label.textValue());
            }
        }
        return result;
    }

    private boolean nameWasSelected(IntentPlans.ModelInput input) {
        var token = input.token();
        return StreamSupport.stream(
            validator
                .parse(plans.request(token.owner(), token.planId(), token.requestId()))
                .path("selection")
                .spliterator(),
            false
        ).anyMatch(
            item ->
                "name".equals(item.path("field").asText()) &&
                item.path("ref").equals(input.resolvedInputs().get("name"))
        );
    }
}
