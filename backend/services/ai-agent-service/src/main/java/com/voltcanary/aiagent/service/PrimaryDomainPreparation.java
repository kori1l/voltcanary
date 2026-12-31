package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.domain.ConversationRedaction;
import com.voltcanary.aiagent.llm.AiResolvedModel;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.orchestration.context.ContextLoaderIds;
import com.voltcanary.aiagent.orchestration.context.ContextSources;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.ContextCompleteness;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts.Session;
import com.voltcanary.aiagent.orchestration.plan.StepPreparationFailure;
import com.voltcanary.aiagent.port.AlertDestinationReads;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.aiagent.port.PrimaryReviewBindings;
import com.voltcanary.aiagent.port.PrimaryTelemetryReads;
import com.voltcanary.aiagent.port.WorkflowContextStore;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** Typed preparation and authorized resource reads, without provider calls or domain mutations. */
public final class PrimaryDomainPreparation
    implements PrimaryDomain, OrchestrationPorts.CommandReviews
{

    /** Durable state of the plan, its reviews and the context issued to each step. */
    public record Stores(
        IntentPlanStore plans,
        PlanStore reviews,
        WorkflowContextStore contexts,
        PrimaryReviewBindings bindings
    ) {}

    public record Dashboards(
        DashboardPlanningContext planning,
        DashboardCompositionCompiler compositions,
        DashboardDraftTarget draftTarget
    ) {}

    /** Reads of the services that own the resources. */
    public record OwnerReads(
        PrimaryDeviceReads devices,
        PrimaryTelemetryReads telemetry,
        AlertDestinationReads destinations
    ) {}

    private final ObjectMapper mapper;
    private final AuthorizedPlanningContext authority;
    private final PrimaryTurnInputs turn;
    private final PrimaryPlannerChoices choices;
    private final PrimaryWorkflowContexts workflows;
    private final PrimaryProposalCheck proposals;
    private final PrimaryCommandPreparation commands;
    private final Clock clock;

    public PrimaryDomainPreparation(
        ObjectMapper mapper,
        ProtocolValidator validator,
        AuthorizedPlanningContext authority,
        Stores stores,
        Dashboards dashboards,
        OwnerReads reads,
        Clock clock
    ) {
        this.mapper = mapper;
        this.clock = clock;
        this.authority = authority;
        turn = new PrimaryTurnInputs(validator, stores, authority);
        choices = new PrimaryPlannerChoices(
            mapper,
            turn,
            authority,
            reads.devices(),
            dashboards.draftTarget()
        );
        workflows = new PrimaryWorkflowContexts(
            mapper,
            validator,
            turn,
            authority,
            dashboards,
            reads
        );
        proposals = new PrimaryProposalCheck(mapper, validator, turn);
        commands = new PrimaryCommandPreparation(
            mapper,
            validator,
            authority,
            stores,
            dashboards,
            new PrimaryCommandPayloads(
                turn,
                new PrimaryDeviceReviewGuard(authority, stores.reviews()),
                reads
            ),
            clock
        );
    }

    @Override
    public String id() {
        return ContextLoaderIds.WORKFLOW_CONTEXT;
    }

    @Override
    public boolean includesBaseReview(IntentPlans.ModelInput input) {
        return !turn.intent(input).equals(DashboardSkillContract.CREATE);
    }

    @Override
    public List<AssistantProtocol.Choice> plannerChoices(
        IntentPlans.ModelInput input,
        Session session
    ) {
        return choices.choices(input, session);
    }

    @Override
    public JsonNode resultSchema() {
        return mapper.valueToTree(
            Map.of(
                "type",
                "object",
                "properties",
                Map.of(
                    "context",
                    Map.of("type", "object"),
                    "operationSchema",
                    Map.of("type", "object")
                ),
                "required",
                List.of("context", "operationSchema"),
                "additionalProperties",
                false
            )
        );
    }

    @Override
    public ContextSources.Page load(
        IntentPlans.ModelInput input,
        Session session,
        JsonNode arguments,
        ContextSources.Position position
    ) {
        if (position != null) throw IntentPlans.reject("WORKFLOW_CURSOR_UNSUPPORTED");
        var context = workflows.build(input, session, arguments);
        turn.save(input, context);
        return page(turn.intent(input), context);
    }

    @Override
    public AssistantProtocol.LoadedContext read(IntentPlans.ModelInput input, Session session) {
        var stored = turn.cached(input);
        var context =
            stored == null ? workflows.build(input, session, mapper.createObjectNode()) : stored;
        authority.revalidate(context.refs(), session.authorization());
        turn.save(input, context);
        var page = page(turn.intent(input), context);
        return new AssistantProtocol.LoadedContext(
            id(),
            page.snapshotId(),
            page.asOf().toString(),
            ContextCompleteness.COMPLETE,
            null,
            page.data()
        );
    }

    private ContextSources.Page page(String intent, AuthorizedPlanningContext.Prepared context) {
        var data = mapper.createObjectNode();
        data.set("context", mapper.valueToTree(context.context()));
        data.set(
            "operationSchema",
            DashboardSkillContract.supports(intent)
                ? DashboardSkillContract.schema(mapper, intent, context.context())
                : mapper.createObjectNode()
        );
        return new ContextSources.Page(
            SkillRegistry.digest(data.toString()),
            clock.instant(),
            data,
            null
        );
    }

    @Override
    public void validateProposal(IntentPlans.ModelInput input, JsonNode response) {
        proposals.validate(input, response);
    }

    @Override
    public OrchestrationPorts.Prepared prepare(
        IntentPlans.ModelInput input,
        AssistantProtocol.Manifest skill,
        AssistantProtocol.Command command,
        Session session
    ) {
        return prepare(input, skill, command, session, null);
    }

    public OrchestrationPorts.Prepared prepare(
        IntentPlans.ModelInput input,
        AssistantProtocol.Manifest skill,
        AssistantProtocol.Command command,
        Session session,
        AiResolvedModel selected
    ) {
        return prepare(input, skill, command, session, selected, (candidate, context) -> {});
    }

    public OrchestrationPorts.Prepared prepare(
        IntentPlans.ModelInput input,
        AssistantProtocol.Manifest skill,
        AssistantProtocol.Command command,
        Session session,
        AiResolvedModel selected,
        BiConsumer<AgentPlan, AuthorizedPlanningContext.Prepared> candidateCheck
    ) {
        try {
            return prepareChecked(input, skill, command, session, selected, candidateCheck);
        } catch (DashboardPreparationRejected rejected) {
            throw new StepPreparationFailure(
                new AssistantProtocol.Diagnostic(
                    rejected.category(),
                    rejected.code(),
                    ConversationRedaction.text(rejected.getMessage()),
                    List.of(),
                    rejected.retriable()
                )
            );
        }
    }

    private OrchestrationPorts.Prepared prepareChecked(
        IntentPlans.ModelInput input,
        AssistantProtocol.Manifest skill,
        AssistantProtocol.Command command,
        Session session,
        AiResolvedModel selected,
        BiConsumer<AgentPlan, AuthorizedPlanningContext.Prepared> candidateCheck
    ) {
        return commands.prepare(
            new PrimaryCommandPreparation.Submission(
                input,
                skill,
                command,
                session,
                turn.cached(input),
                skill.intentId().equals(DashboardSkillContract.CREATE)
                    ? null
                    : turn.base(input, session),
                turn.stepId(input)
            ),
            selected,
            candidateCheck
        );
    }
}
