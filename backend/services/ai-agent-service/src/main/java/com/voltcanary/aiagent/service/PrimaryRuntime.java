package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.adapter.ExistingModelAvailability;
import com.voltcanary.aiagent.adapter.PrimaryModelTransport;
import com.voltcanary.aiagent.devicegroup.DeviceGroupSkill;
import com.voltcanary.aiagent.llm.AiResolvedModel;
import com.voltcanary.aiagent.llm.adapter.AiAgentModelRunRecorder;
import com.voltcanary.aiagent.llm.adapter.AiModelResolver;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.collaboration.CollaborationStore;
import com.voltcanary.aiagent.orchestration.context.BoundedSkillRequests;
import com.voltcanary.aiagent.orchestration.context.ContextLoading;
import com.voltcanary.aiagent.orchestration.context.ContextSources;
import com.voltcanary.aiagent.orchestration.context.DialogueContext;
import com.voltcanary.aiagent.orchestration.context.StepContextLoads;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.ModelCallPhase;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.plan.IntentOrchestration;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanActions;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanGraph;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.orchestration.plan.RoutedIntentModels;
import com.voltcanary.aiagent.orchestration.routing.AttemptLedger;
import com.voltcanary.aiagent.orchestration.routing.RoutedModelCalls;
import com.voltcanary.aiagent.port.AssistantTraces;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Main application composition. Each phase shares the same A2 ledger and immutable pinned route. */
public final class PrimaryRuntime {

    private static final int MAX_CONTEXT_REQUEST_BYTES = 220_000;
    private static final Duration PLAN_LIFETIME = Duration.ofHours(12);

    public record Infrastructure(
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
        com.voltcanary.aiagent.orchestration.plan.AgentGraphRunner graphRunner,
        CollaborationStore collaboration,
        AuthorizedPlanningContext authority,
        io.micrometer.observation.ObservationRegistry observations,
        Clock clock
    ) {}

    public record Engine(
        IntentOrchestration turns,
        IntentPlanActions actions,
        IntentOrchestration.Skills skills,
        String policyId,
        String policyVersion
    ) {}

    private final Infrastructure ports;
    private final SkillRegistry registry;
    private final PrimaryDomain domain;
    private final PrimaryExecutionProfile profile;
    private final WidgetCatalogueSearch catalogueSearch;

    public String graphEngine() {
        return ports.graphRunner().engine();
    }

    public String graphDefinition() {
        return ports.graphRunner().version();
    }

    public PrimaryRuntime(Infrastructure ports, SkillRegistry registry, PrimaryDomain domain) {
        this(ports, registry, domain, PrimaryExecutionProfile.STANDARD);
    }

    public PrimaryRuntime(
        Infrastructure ports,
        SkillRegistry registry,
        PrimaryDomain domain,
        PrimaryExecutionProfile profile
    ) {
        this(ports, registry, domain, profile, new WidgetCatalogueSearch(ports.mapper(), null));
    }

    public PrimaryRuntime(
        Infrastructure ports,
        SkillRegistry registry,
        PrimaryDomain domain,
        PrimaryExecutionProfile profile,
        WidgetCatalogueSearch catalogueSearch
    ) {
        this.ports = ports;
        this.registry = registry;
        this.domain = domain;
        this.profile = profile;
        this.catalogueSearch = catalogueSearch;
    }

    public IntentPlanActions actions() {
        return new IntentPlanActions(
            ports.plans(),
            ports.receipts(),
            ports.mapper(),
            ports.validator(),
            ports.traces(),
            ports.ledger(),
            ports.graphRunner()
        );
    }

    public Engine engine(OrchestrationPorts.Session session, AiResolvedModel selected) {
        var capabilities = domain.capabilities(session);
        var names = offeredIntents(capabilities);
        var skills = new IntentOrchestration.Skills(Set.copyOf(names), capabilities);
        var routing = PrimaryRoutingPolicy.of(
            selected,
            profile,
            names,
            catalogueSearch.identity(),
            registry.versionDigest(skills.authorized(), capabilities)
        );
        var transport = new PrimaryModelTransport(
            ports.mapper(),
            selected,
            session.user(),
            ports.runs(),
            catalogueSearch,
            ports.observations()
        );
        var availability = new ExistingModelAvailability(
            ports.validator(),
            ports.resolver(),
            session.user(),
            Map.of(routing.model(), Set.of(routing.outputMode())),
            Set.of(),
            Map.of()
        );
        var calls = new RoutedModelCalls(
            ports.mapper(),
            ports.validator(),
            registry,
            ports.ledger(),
            ports.traces(),
            ports.clock()
        );
        var models = models(routing, skills, calls, availability, transport);
        var runtime = new IntentOrchestration.Runtime(
            ports.mapper(),
            ports.validator(),
            ports.clock(),
            PLAN_LIFETIME,
            ports.traces(),
            ports.graphRunner(),
            new PrimaryNameConsultation(ports, skills, routing, calls, availability, transport),
            ports.ledger()::accepted
        );
        var assessment = new DashboardAssessment(ports.mapper(), models, ports.traces());
        return new Engine(
            new IntentOrchestration(
                ports.plans(),
                new IntentPlanGraph(registry, ports.validator(), ports.mapper()),
                models,
                (input, skill, command, current) ->
                    domain.prepare(
                        input,
                        skill,
                        command,
                        current,
                        selected,
                        (candidatePlan, context) -> {
                            if (profile.modelJudge()) assessment.verify(
                                input,
                                current,
                                candidatePlan
                            );
                        }
                    ),
                ports.receipts(),
                runtime
            ),
            actions(),
            skills,
            routing.policy().policyId(),
            routing.policy().policyVersion()
        );
    }

    private List<String> offeredIntents(Set<String> capabilities) {
        var allNames = Stream.concat(
            Arrays.stream(AgentTool.values()).map(Enum::name),
            Stream.of(DashboardSkillContract.REFINE, DeviceGroupSkill.INTENT)
        )
            .filter(
                intent ->
                    !AgentTool.CREATE_DATA_SOURCE.name().equals(intent) ||
                    ports.authority().hslSourceAvailable()
            )
            .toList();
        var available = registry
            .catalogue(Set.copyOf(allNames), capabilities)
            .stream()
            .map(AssistantProtocol.IntentSummary::intentId)
            .collect(Collectors.toSet());
        return allNames.stream().filter(available::contains).toList();
    }

    private RoutedIntentModels models(
        PrimaryRoutingPolicy routing,
        IntentOrchestration.Skills skills,
        RoutedModelCalls calls,
        ExistingModelAvailability availability,
        PrimaryModelTransport transport
    ) {
        var planner = new PlannerProposalCheck(
            ports.mapper(),
            ports.validator(),
            registry,
            ports.plans(),
            skills
        );
        return new RoutedIntentModels(
            calls,
            requests(routing, skills),
            (input, current, phase) ->
                new RoutedIntentModels.Route(
                    ports.mapper().valueToTree(routing.policy()),
                    routing.selection(phase),
                    skills.authorized(),
                    skills.capabilities(),
                    availability,
                    phase == ModelCallPhase.PLANNER
                        ? transport.withPlannerBindings(
                              PrimaryPlannerBindings.scope(registry, input, skills)
                          )
                        : transport,
                    proposal -> {
                        if (phase == ModelCallPhase.PLANNER) planner.validate(
                            input,
                            current,
                            proposal
                        );
                        else if (phase != ModelCallPhase.VERIFY) domain.validateProposal(
                            input,
                            proposal
                        );
                    }
                ),
            ports.plans(),
            ports.validator(),
            profile.automaticCorrections(),
            ports.graphRunner(),
            ports.clock()
        );
    }

    private BoundedSkillRequests requests(
        PrimaryRoutingPolicy routing,
        IntentOrchestration.Skills skills
    ) {
        return new BoundedSkillRequests(
            ports.mapper(),
            ports.validator(),
            registry,
            new DialogueContext(
                ports.mapper(),
                ports.validator(),
                ports.plans(),
                ports.history(),
                ports.loading(),
                MAX_CONTEXT_REQUEST_BYTES
            ),
            new StepContextLoads(
                ports.mapper(),
                ports.validator(),
                ports.plans(),
                ports.loading(),
                ports.ledger(),
                routing.policy()
            ),
            new ContextSources.Authorized(
                (input, current) -> skills,
                ports.receipts(),
                ports.reviews(),
                domain
            ),
            ports.clock()
        );
    }
}
