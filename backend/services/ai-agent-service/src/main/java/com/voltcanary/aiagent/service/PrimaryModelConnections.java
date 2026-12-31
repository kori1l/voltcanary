package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.adapter.ExistingModelAvailability;
import com.voltcanary.aiagent.adapter.PrimaryModelTransport;
import com.voltcanary.aiagent.llm.AiResolvedModel;
import com.voltcanary.aiagent.llm.adapter.AiAgentModelRunRecorder;
import com.voltcanary.aiagent.llm.adapter.AiModelResolver;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.orchestration.routing.ModelRouting;
import io.micrometer.observation.ObservationRegistry;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;

/** Connects a session to the model it selected. */
@RequiredArgsConstructor
public final class PrimaryModelConnections {

    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final AiModelResolver resolver;
    private final AiAgentModelRunRecorder runs;
    private final WidgetCatalogueSearch catalogueSearch;
    private final ObservationRegistry observations;

    PrimaryModelTransport transport(OrchestrationPorts.Session session, AiResolvedModel selected) {
        return new PrimaryModelTransport(
            mapper,
            selected,
            session.user(),
            runs,
            catalogueSearch,
            observations
        );
    }

    ModelRouting.Availability availability(
        OrchestrationPorts.Session session,
        PrimaryRoutingPolicy routing
    ) {
        return new ExistingModelAvailability(
            validator,
            resolver,
            session.user(),
            Map.of(routing.model(), Set.of(routing.outputMode())),
            Set.of(),
            Map.of()
        );
    }
}
