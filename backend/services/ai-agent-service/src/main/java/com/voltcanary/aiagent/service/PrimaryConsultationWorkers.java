package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.collaboration.CollaborationStore;
import com.voltcanary.aiagent.orchestration.collaboration.ConsultationContracts;
import com.voltcanary.aiagent.orchestration.collaboration.ConsultationExchange;
import com.voltcanary.aiagent.orchestration.collaboration.ConsultationPolicy;
import com.voltcanary.aiagent.orchestration.collaboration.ConsultationWorker;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.plan.AgentGraphRunner;
import com.voltcanary.aiagent.orchestration.routing.AttemptLedger;
import com.voltcanary.aiagent.orchestration.routing.RoutedModelCalls;
import java.time.Clock;
import lombok.RequiredArgsConstructor;

/** Creates the worker that carries out the consultations of one set of contracts. */
@RequiredArgsConstructor
public final class PrimaryConsultationWorkers {

    private final CollaborationStore collaboration;
    private final RoutedModelCalls calls;
    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final AttemptLedger ledger;
    private final AgentGraphRunner graphRunner;
    private final Clock clock;

    ConsultationWorker worker(ConsultationContracts contracts) {
        var policy = new ConsultationPolicy(contracts, mapper);
        return new ConsultationWorker(
            collaboration,
            policy,
            new ConsultationExchange(policy, contracts, calls, mapper, validator),
            ledger,
            graphRunner,
            validator,
            clock
        );
    }
}
