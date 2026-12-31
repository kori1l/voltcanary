package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.orchestration.collaboration.ConsultationContracts;
import com.voltcanary.aiagent.orchestration.collaboration.ConsultationExchange;
import com.voltcanary.aiagent.orchestration.collaboration.ConsultationPolicy;
import com.voltcanary.aiagent.orchestration.collaboration.ConsultationWorker;
import com.voltcanary.aiagent.orchestration.collaboration.NameConsultation;
import com.voltcanary.aiagent.orchestration.collaboration.Requirements;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.ContextCompleteness;
import com.voltcanary.aiagent.orchestration.contract.ModelCallPhase;
import com.voltcanary.aiagent.orchestration.plan.IntentOrchestration;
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
final class PrimaryNameConsultation implements OrchestrationPorts.Consultation {

    private static final int MAX_UI_TARGET_DEVICES = 20;
    private static final int MAX_TARGET_LABEL_CHARACTERS = 255;

    private final PrimaryRuntime.Infrastructure ports;
    private final IntentOrchestration.Skills skills;
    private final PrimaryRoutingPolicy routing;
    private final RoutedModelCalls calls;
    private final ModelRouting.Availability availability;
    private final RoutedModelCalls.WireAdapter transport;

    @Override
    public boolean run(
        IntentPlans.ModelInput input,
        String step,
        OrchestrationPorts.Session session,
        boolean nameRequested
    ) {
        return new NameConsultation(ports.collaboration(), ports.mapper()).run(
            input,
            step,
            (root, task) -> evidence(root, session),
            route(input.token()),
            this::worker,
            ports.validator(),
            nameRequested,
            (task, request) -> deviceLabels(input, step, session, request),
            nameWasSelected(input)
        );
    }

    private ConsultationWorker.Evidence evidence(
        IntentPlans.Token root,
        OrchestrationPorts.Session session
    ) {
        if (
            !root.owner().equals(ports.authority().scope(session.user(), session.authorization()))
        ) {
            throw Requirements.conflict("CONSULTATION_AUTHORITY_CHANGED");
        }
        return new ConsultationWorker.Evidence(
            Map.of(),
            Map.of(),
            Set.of(),
            root.owner().accountId().toString()
        );
    }

    private ConsultationWorker.Route route(IntentPlans.Token token) {
        var correlation = new AssistantTraceRecorder.Correlation(
            token.owner(),
            token.conversationId(),
            token.messageId(),
            token.requestId(),
            token.requestId()
        );
        return new ConsultationWorker.Route(
            ports.mapper().valueToTree(routing.policy()),
            routing.selection(ModelCallPhase.CONSULT),
            availability,
            correlation,
            transport
        );
    }

    private ConsultationWorker worker(ConsultationContracts contracts) {
        var policy = new ConsultationPolicy(contracts, ports.mapper());
        return new ConsultationWorker(
            ports.collaboration(),
            policy,
            new ConsultationExchange(policy, contracts, calls, ports.mapper(), ports.validator()),
            ports.ledger(),
            ports.graphRunner(),
            ports.validator(),
            ports.clock()
        );
    }

    /** Only the names of the devices leave the loaded context. */
    private JsonNode deviceLabels(
        IntentPlans.ModelInput input,
        String step,
        OrchestrationPorts.Session session,
        JsonNode request
    ) {
        if (
            !input.resolvedInputs().containsKey("deviceId") &&
            !input.resolvedInputs().containsKey("deviceIds")
        ) return null;
        var loaded = ports
            .loading()
            .load(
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
        if (loaded.completeness() != ContextCompleteness.COMPLETE) return null;
        var result = ports
            .mapper()
            .createObjectNode()
            .put("loaderId", loaded.loaderId())
            .put("snapshotId", loaded.snapshotId());
        var labels = result.putArray("deviceLabels");
        var devices = loaded.data().at("/context/dashboardDevices");
        if (
            !devices.isArray() || devices.isEmpty() || devices.size() > MAX_UI_TARGET_DEVICES
        ) return null;
        for (var device : devices) {
            var label = device.path("name");
            if (
                label.isTextual() && label.textValue().length() <= MAX_TARGET_LABEL_CHARACTERS
            ) labels.add(label.textValue());
        }
        return result;
    }

    private boolean nameWasSelected(IntentPlans.ModelInput input) {
        var token = input.token();
        return StreamSupport.stream(
            ports
                .validator()
                .parse(ports.plans().request(token.owner(), token.planId(), token.requestId()))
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
