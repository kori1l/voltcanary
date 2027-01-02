package com.voltcanary.aiagent.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.adapter.AlertDestinationHttpReads;
import com.voltcanary.aiagent.adapter.AlertHttpReads;
import com.voltcanary.aiagent.adapter.JdbcWorkflowContextStore;
import com.voltcanary.aiagent.adapter.PrimaryDeviceHttpReads;
import com.voltcanary.aiagent.adapter.PrimaryOrchestrationJournal;
import com.voltcanary.aiagent.adapter.PrimaryTelemetryHttpReads;
import com.voltcanary.aiagent.adapter.langgraph4j.LangGraphAgentRunner;
import com.voltcanary.aiagent.conversation.ConversationStore;
import com.voltcanary.aiagent.devicegroup.DeviceGroupPrimaryDomain;
import com.voltcanary.aiagent.devicegroup.DeviceGroupWorkflow;
import com.voltcanary.aiagent.llm.adapter.AiModelResolver;
import com.voltcanary.aiagent.nativeops.NativePrimaryDomain;
import com.voltcanary.aiagent.nativeops.NativeTableWorkflow;
import com.voltcanary.aiagent.orchestration.context.ContextSources;
import com.voltcanary.aiagent.orchestration.context.WorkflowContextStore;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.plan.AgentGraphRunner;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.aiagent.repository.AiModelConfigRepository;
import com.voltcanary.aiagent.service.AiAgentOrchestrator;
import com.voltcanary.aiagent.service.AlertChoices;
import com.voltcanary.aiagent.service.AlertCommandReviews;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.service.DashboardCompositionCompiler;
import com.voltcanary.aiagent.service.DashboardDraftTarget;
import com.voltcanary.aiagent.service.DashboardPlanningContext;
import com.voltcanary.aiagent.service.LegacyAssistantContinuation;
import com.voltcanary.aiagent.service.PrimaryAssistant;
import com.voltcanary.aiagent.service.PrimaryCommandPayloads;
import com.voltcanary.aiagent.service.PrimaryCommandPreparation;
import com.voltcanary.aiagent.service.PrimaryDashboardReviews;
import com.voltcanary.aiagent.service.PrimaryDeviceReviewGuard;
import com.voltcanary.aiagent.service.PrimaryDomain;
import com.voltcanary.aiagent.service.PrimaryDomainPreparation;
import com.voltcanary.aiagent.service.PrimaryPlannerChoices;
import com.voltcanary.aiagent.service.PrimaryProposalCheck;
import com.voltcanary.aiagent.service.PrimaryRuntime;
import com.voltcanary.aiagent.service.PrimaryTurnInputs;
import com.voltcanary.aiagent.service.PrimaryWorkflowContexts;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import com.voltcanary.aiagent.settings.PrimaryAssistantProperties;
import com.voltcanary.aiagent.vehicle.VehicleInputs;
import com.voltcanary.aiagent.vehicle.VehicleMonitoringOwner;
import com.voltcanary.aiagent.vehicle.VehiclePrimaryDomain;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
public class PrimaryAssistantConfiguration {

    @Bean
    AgentGraphRunner agentGraphRunner() {
        return new LangGraphAgentRunner();
    }

    @Bean
    PrimaryAssistant primaryAssistant(
        PrimaryRuntime runtime,
        PrimaryOrchestrationJournal journal,
        IntentPlanStore plans,
        ConversationStore conversations,
        AiAgentOrchestrator reviews,
        AiModelResolver models,
        AiModelConfigRepository configs,
        AuthorizedPlanningContext authority,
        ObjectMapper mapper,
        PrimaryAssistantProperties properties,
        LegacyAssistantContinuation legacy,
        Clock clock
    ) {
        return new PrimaryAssistant(
            runtime,
            journal,
            plans,
            conversations,
            reviews,
            models,
            configs,
            authority,
            mapper,
            properties,
            legacy,
            clock
        );
    }

    @Bean
    LegacyAssistantContinuation legacyAssistantContinuation(
        PlanStore reviews,
        ConversationStore conversations,
        ObjectMapper mapper,
        TransactionTemplate transactions
    ) {
        return new LegacyAssistantContinuation(reviews, conversations, mapper, transactions);
    }

    @Bean
    PrimaryOrchestrationJournal primaryJournal(
        JdbcTemplate jdbc,
        IntentPlanStore plans,
        ObjectMapper mapper
    ) {
        return new PrimaryOrchestrationJournal(jdbc, plans, mapper);
    }

    @Bean
    static PrimaryDeviceReads primaryDeviceReads(
        AiAgentProperties properties,
        RestClient.Builder builder
    ) {
        return new PrimaryDeviceHttpReads(
            builder.clone().baseUrl(properties.getServices().getDeviceBaseUrl()).build()
        );
    }

    @Bean
    static WorkflowContextStore workflowContexts(
        JdbcTemplate jdbc,
        ObjectMapper mapper,
        ProtocolValidator validator
    ) {
        return new JdbcWorkflowContextStore(jdbc, mapper, validator);
    }

    @Bean
    public static PrimaryDomainPreparation primaryDomain(
        ObjectMapper mapper,
        ProtocolValidator validator,
        IntentPlanStore plans,
        PlanStore reviews,
        AuthorizedPlanningContext authority,
        DashboardPlanningContext dashboards,
        AiAgentProperties properties,
        RestClient.Builder builder,
        PrimaryOrchestrationJournal journal,
        JdbcTemplate jdbc,
        Clock clock
    ) {
        var drafts = new DashboardDraftTarget(
            builder,
            properties.getServices().getDashboardBaseUrl(),
            mapper,
            reviews
        );
        var devices = primaryDeviceReads(properties, builder);
        var telemetry = new PrimaryTelemetryHttpReads(
            builder.clone().baseUrl(properties.getServices().getTelemetryBaseUrl()).build()
        );
        var alertClient = alertClient(properties, builder);
        var destinations = new AlertDestinationHttpReads(alertClient);
        var alerts = new AlertHttpReads(alertClient);
        var turn = new PrimaryTurnInputs(
            validator,
            plans,
            reviews,
            workflowContexts(jdbc, mapper, validator),
            authority
        );
        var payloads = new PrimaryCommandPayloads(
            new PrimaryDeviceReviewGuard(authority, reviews),
            devices,
            new AlertCommandReviews(turn, devices, telemetry, destinations, alerts)
        );
        var compositions = new DashboardCompositionCompiler(properties, builder, mapper);
        return new PrimaryDomainPreparation(
            mapper,
            authority,
            turn,
            new PrimaryPlannerChoices(mapper, turn, authority, devices, drafts),
            new PrimaryWorkflowContexts(
                mapper,
                validator,
                turn,
                authority,
                dashboards,
                drafts,
                telemetry,
                destinations,
                devices,
                new AlertChoices(alerts, destinations, devices)
            ),
            new PrimaryProposalCheck(mapper, validator, turn),
            new PrimaryCommandPreparation(
                mapper,
                reviews,
                authority,
                journal,
                new PrimaryDashboardReviews(
                    mapper,
                    validator,
                    reviews,
                    authority,
                    compositions,
                    drafts
                ),
                drafts,
                payloads,
                clock
            ),
            clock
        );
    }

    private static RestClient alertClient(
        AiAgentProperties properties,
        RestClient.Builder builder
    ) {
        return builder.clone().baseUrl(properties.getServices().getAlertBaseUrl()).build();
    }

    @Bean
    PrimaryDomain primaryDomainExtensions(
        PrimaryDomainPreparation existing,
        NativeTableWorkflow nativeTables,
        IntentPlanStore plans,
        VehicleMonitoringOwner vehicleOwner,
        ObjectMapper mapper,
        ProtocolValidator validator,
        PlanStore reviews,
        AuthorizedPlanningContext authority,
        PrimaryOrchestrationJournal journal,
        ContextSources.History history,
        Clock clock
    ) {
        var vehicles = new VehiclePrimaryDomain(
            new NativePrimaryDomain(existing, nativeTables, plans),
            vehicleOwner,
            mapper,
            new VehicleInputs(plans, validator, mapper),
            reviews,
            authority,
            journal,
            clock
        );
        var groups = new DeviceGroupWorkflow(
            mapper,
            validator,
            plans,
            reviews,
            authority,
            history,
            journal,
            clock
        );
        return new DeviceGroupPrimaryDomain(vehicles, groups, reviews, mapper);
    }
}
