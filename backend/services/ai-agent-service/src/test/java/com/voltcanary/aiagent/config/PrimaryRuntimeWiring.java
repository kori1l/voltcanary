package com.voltcanary.aiagent.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.conversation.AssistantTraces;
import com.voltcanary.aiagent.llm.adapter.AiAgentModelRunRecorder;
import com.voltcanary.aiagent.llm.adapter.AiModelResolver;
import com.voltcanary.aiagent.orchestration.collaboration.CollaborationStore;
import com.voltcanary.aiagent.orchestration.context.ContextLoading;
import com.voltcanary.aiagent.orchestration.context.ContextSources;
import com.voltcanary.aiagent.orchestration.context.WorkflowContextStore;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.plan.AgentGraphRunner;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.orchestration.routing.AttemptLedger;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.service.PrimaryDomain;
import com.voltcanary.aiagent.service.PrimaryRuntime;
import com.voltcanary.aiagent.service.WidgetCatalogueSearch;
import com.voltcanary.aiagent.settings.PrimaryAssistantProperties;
import io.micrometer.observation.ObservationRegistry;
import java.time.Clock;

/** Composes the runtime with the production configuration, without a Spring context. */
public record PrimaryRuntimeWiring(
    ObjectMapper mapper,
    ProtocolValidator validator,
    IntentPlanStore plans,
    AttemptLedger ledger,
    ContextSources.History history,
    ContextSources.Reviews reviews,
    ContextLoading loading,
    OrchestrationPorts.Receipts receipts,
    AssistantTraces traces,
    AiModelResolver resolver,
    AiAgentModelRunRecorder runs,
    AgentGraphRunner runner,
    CollaborationStore collaboration,
    AuthorizedPlanningContext authority,
    SkillRegistry registry,
    PrimaryDomain domain,
    PrimaryDeviceReads devices,
    WorkflowContextStore contexts,
    Clock clock
) {
    public PrimaryRuntime runtime() {
        var beans = new PrimaryRuntimeConfiguration();
        var properties = new PrimaryAssistantProperties();
        var catalogue = new WidgetCatalogueSearch(mapper, null);
        var calls = beans.primaryModelCalls(mapper, validator, registry, ledger, traces, clock);
        var requests = beans.primaryTurnRequests(
            mapper,
            validator,
            registry,
            plans,
            loading,
            ledger,
            history,
            reviews,
            receipts,
            domain,
            clock
        );
        var routes = beans.primaryModelRoutes(mapper, validator, registry, plans, domain);
        var workers = beans.primaryConsultationWorkers(
            collaboration,
            calls,
            mapper,
            validator,
            ledger,
            runner,
            clock
        );
        var intake = beans.intentTurnIntake(plans, runner, mapper, validator, ledger, clock);
        return beans.primaryRuntime(
            beans.primarySessionRouting(registry, domain, authority, properties, catalogue),
            beans.primaryModelConnections(
                mapper,
                validator,
                resolver,
                runs,
                catalogue,
                ObservationRegistry.NOOP
            ),
            beans.primarySessionModels(
                calls,
                requests,
                routes,
                plans,
                validator,
                properties,
                runner,
                clock
            ),
            beans.primaryNameConsultation(
                collaboration,
                mapper,
                validator,
                authority,
                plans,
                loading,
                workers
            ),
            beans.primaryCommandReviews(mapper, domain, properties, traces),
            beans.intentOrchestrations(
                plans,
                registry,
                receipts,
                intake,
                mapper,
                validator,
                traces,
                runner,
                devices,
                contexts
            ),
            beans.intentPlanActions(plans, receipts, mapper, validator, traces, ledger, runner),
            runner
        );
    }
}
