package com.voltcanary.aiagent.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.conversation.AssistantTraces;
import com.voltcanary.aiagent.llm.adapter.AiAgentModelRunRecorder;
import com.voltcanary.aiagent.llm.adapter.AiModelResolver;
import com.voltcanary.aiagent.orchestration.collaboration.CollaborationStore;
import com.voltcanary.aiagent.orchestration.context.ConfirmedContext;
import com.voltcanary.aiagent.orchestration.context.ContextLoading;
import com.voltcanary.aiagent.orchestration.context.ContextSources;
import com.voltcanary.aiagent.orchestration.context.DialogueContext;
import com.voltcanary.aiagent.orchestration.context.WorkflowContextStore;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.plan.AgentGraphRunner;
import com.voltcanary.aiagent.orchestration.plan.IntentOrchestrations;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanActions;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanGraph;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.IntentTurnIntake;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.orchestration.routing.AttemptLedger;
import com.voltcanary.aiagent.orchestration.routing.RoutedModelCalls;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.service.DeviceQuestionChoices;
import com.voltcanary.aiagent.service.PlannerProposalCheck;
import com.voltcanary.aiagent.service.PrimaryCommandReviews;
import com.voltcanary.aiagent.service.PrimaryConsultationWorkers;
import com.voltcanary.aiagent.service.PrimaryDomain;
import com.voltcanary.aiagent.service.PrimaryModelConnections;
import com.voltcanary.aiagent.service.PrimaryModelRoutes;
import com.voltcanary.aiagent.service.PrimaryNameConsultation;
import com.voltcanary.aiagent.service.PrimaryRuntime;
import com.voltcanary.aiagent.service.PrimarySessionModels;
import com.voltcanary.aiagent.service.PrimarySessionRouting;
import com.voltcanary.aiagent.service.PrimaryTurnRequests;
import com.voltcanary.aiagent.service.WidgetCatalogueSearch;
import com.voltcanary.aiagent.settings.PrimaryAssistantProperties;
import io.micrometer.observation.ObservationRegistry;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Builds the parts of the primary runtime; each part receives only what it uses. */
@Configuration(proxyBeanMethods = false)
class PrimaryRuntimeConfiguration {

    static final String DOMAIN = "primaryDomainExtensions";
    private static final int MAX_CONTEXT_REQUEST_BYTES = 220_000;
    private static final Duration PLAN_LIFETIME = Duration.ofHours(12);

    @Bean
    RoutedModelCalls primaryModelCalls(
        ObjectMapper mapper,
        ProtocolValidator validator,
        SkillRegistry registry,
        AttemptLedger ledger,
        AssistantTraces traces,
        Clock clock
    ) {
        return new RoutedModelCalls(mapper, validator, registry, ledger, traces, clock);
    }

    @Bean
    PrimaryTurnRequests primaryTurnRequests(
        ObjectMapper mapper,
        ProtocolValidator validator,
        SkillRegistry registry,
        IntentPlanStore plans,
        ContextLoading loading,
        AttemptLedger ledger,
        ContextSources.History history,
        ContextSources.Reviews reviews,
        OrchestrationPorts.Receipts receipts,
        @Qualifier(DOMAIN) PrimaryDomain domain,
        Clock clock
    ) {
        return new PrimaryTurnRequests(
            mapper,
            validator,
            registry,
            plans,
            loading,
            ledger,
            new DialogueContext(
                mapper,
                validator,
                plans,
                history,
                loading,
                MAX_CONTEXT_REQUEST_BYTES
            ),
            new ConfirmedContext(receipts, reviews, domain),
            clock
        );
    }

    @Bean
    PrimaryModelRoutes primaryModelRoutes(
        ObjectMapper mapper,
        ProtocolValidator validator,
        SkillRegistry registry,
        IntentPlanStore plans,
        @Qualifier(DOMAIN) PrimaryDomain domain
    ) {
        return new PrimaryModelRoutes(
            mapper,
            registry,
            new PlannerProposalCheck(mapper, validator, registry, plans),
            domain
        );
    }

    @Bean
    PrimarySessionModels primarySessionModels(
        RoutedModelCalls calls,
        PrimaryTurnRequests requests,
        PrimaryModelRoutes routes,
        IntentPlanStore plans,
        ProtocolValidator validator,
        PrimaryAssistantProperties properties,
        AgentGraphRunner graphRunner,
        Clock clock
    ) {
        return new PrimarySessionModels(
            calls,
            requests,
            routes,
            plans,
            validator,
            properties.getProfile(),
            graphRunner,
            clock
        );
    }

    @Bean
    PrimarySessionRouting primarySessionRouting(
        SkillRegistry registry,
        @Qualifier(DOMAIN) PrimaryDomain domain,
        AuthorizedPlanningContext authority,
        PrimaryAssistantProperties properties,
        WidgetCatalogueSearch catalogueSearch
    ) {
        return new PrimarySessionRouting(
            registry,
            domain,
            authority,
            properties.getProfile(),
            catalogueSearch
        );
    }

    @Bean
    PrimaryModelConnections primaryModelConnections(
        ObjectMapper mapper,
        ProtocolValidator validator,
        AiModelResolver resolver,
        AiAgentModelRunRecorder runs,
        WidgetCatalogueSearch catalogueSearch,
        ObservationRegistry observations
    ) {
        return new PrimaryModelConnections(
            mapper,
            validator,
            resolver,
            runs,
            catalogueSearch,
            observations
        );
    }

    @Bean
    PrimaryConsultationWorkers primaryConsultationWorkers(
        CollaborationStore collaboration,
        RoutedModelCalls calls,
        ObjectMapper mapper,
        ProtocolValidator validator,
        AttemptLedger ledger,
        AgentGraphRunner graphRunner,
        Clock clock
    ) {
        return new PrimaryConsultationWorkers(
            collaboration,
            calls,
            mapper,
            validator,
            ledger,
            graphRunner,
            clock
        );
    }

    @Bean
    PrimaryNameConsultation primaryNameConsultation(
        CollaborationStore collaboration,
        ObjectMapper mapper,
        ProtocolValidator validator,
        AuthorizedPlanningContext authority,
        IntentPlanStore plans,
        ContextLoading loading,
        PrimaryConsultationWorkers workers
    ) {
        return new PrimaryNameConsultation(
            collaboration,
            mapper,
            validator,
            authority,
            plans,
            loading,
            workers
        );
    }

    @Bean
    PrimaryCommandReviews primaryCommandReviews(
        ObjectMapper mapper,
        @Qualifier(DOMAIN) PrimaryDomain domain,
        PrimaryAssistantProperties properties,
        AssistantTraces traces
    ) {
        return new PrimaryCommandReviews(mapper, domain, properties.getProfile(), traces);
    }

    @Bean
    IntentTurnIntake intentTurnIntake(
        IntentPlanStore plans,
        AgentGraphRunner graphRunner,
        ObjectMapper mapper,
        ProtocolValidator validator,
        AttemptLedger ledger,
        Clock clock
    ) {
        return new IntentTurnIntake(
            plans,
            graphRunner,
            mapper,
            validator,
            clock,
            PLAN_LIFETIME,
            ledger::accepted
        );
    }

    @Bean
    IntentOrchestrations intentOrchestrations(
        IntentPlanStore plans,
        SkillRegistry registry,
        OrchestrationPorts.Receipts receipts,
        IntentTurnIntake intake,
        ObjectMapper mapper,
        ProtocolValidator validator,
        AssistantTraces traces,
        AgentGraphRunner graphRunner,
        PrimaryDeviceReads devices,
        WorkflowContextStore contexts
    ) {
        return new IntentOrchestrations(
            plans,
            new IntentPlanGraph(registry, validator, mapper),
            receipts,
            intake,
            mapper,
            validator,
            traces,
            graphRunner,
            new DeviceQuestionChoices(devices, contexts)
        );
    }

    @Bean
    IntentPlanActions intentPlanActions(
        IntentPlanStore plans,
        OrchestrationPorts.Receipts receipts,
        ObjectMapper mapper,
        ProtocolValidator validator,
        AssistantTraces traces,
        AttemptLedger ledger,
        AgentGraphRunner graphRunner
    ) {
        return new IntentPlanActions(
            plans,
            receipts,
            mapper,
            validator,
            traces,
            ledger,
            graphRunner
        );
    }

    @Bean
    PrimaryRuntime primaryRuntime(
        PrimarySessionRouting sessions,
        PrimaryModelConnections connections,
        PrimarySessionModels sessionModels,
        PrimaryNameConsultation consultations,
        PrimaryCommandReviews reviews,
        IntentOrchestrations orchestrations,
        IntentPlanActions actions,
        AgentGraphRunner graphRunner
    ) {
        return new PrimaryRuntime(
            sessions,
            connections,
            sessionModels,
            consultations,
            reviews,
            orchestrations,
            actions,
            graphRunner
        );
    }
}
