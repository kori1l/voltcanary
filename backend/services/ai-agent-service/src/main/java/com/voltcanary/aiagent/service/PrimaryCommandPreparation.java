package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.i18n.AlertMessages;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.llm.AiResolvedModel;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts.Session;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.port.PrimaryReviewBindings;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Command admission and review persistence, independent of context discovery. */
@RequiredArgsConstructor
public final class PrimaryCommandPreparation {

    private static final Set<PlanningResourceKind> REVALIDATED_SELECTION_KINDS = Set.of(
        PlanningResourceKind.DEVICE,
        PlanningResourceKind.LOCATION,
        PlanningResourceKind.ALERT,
        PlanningResourceKind.RULE
    );

    private final ObjectMapper mapper;
    private final PlanStore reviews;
    private final AuthorizedPlanningContext authority;
    private final PrimaryReviewBindings journal;
    private final PrimaryDashboardReviews dashboards;
    private final DashboardDraftTarget draftTarget;
    private final PrimaryCommandPayloads payloads;
    private final Clock clock;

    /** A proposed command with everything known about its step; the prior review can be null. */
    record Submission(
        IntentPlans.ModelInput input,
        AssistantProtocol.Manifest skill,
        AssistantProtocol.Command command,
        Session session,
        AuthorizedPlanningContext.Prepared context,
        PlanStore.Stored prior,
        String step,
        DashboardGoalScope goals
    ) {}

    OrchestrationPorts.Prepared prepare(
        Submission submission,
        AiResolvedModel selected,
        DashboardCandidateCheck candidateCheck
    ) {
        var session = submission.session();
        var prior = submission.prior();
        String intent = submission.skill().intentId();
        if (submission.context() == null || !submission.context().scope().equals(session.owner())) {
            throw IntentPlans.reject("WORKFLOW_CONTEXT_MISSING");
        }
        authority.revalidate(submission.context().refs(), session.authorization());
        var tool = intent.equals(DashboardSkillContract.REFINE)
            ? AgentTool.CREATE_DASHBOARD
            : AgentTool.valueOf(intent);
        Map<String, Object> proposed = mapper.convertValue(
            submission.command().payload(),
            new TypeReference<Map<String, Object>>() {}
        );
        new PlanningInputGuard().inspect(proposed);
        var admitted = payloads.admit(submission, tool, proposed);
        var action = new AgentAction(
            UUID.randomUUID(),
            tool,
            readTitle(tool, intent),
            admitted.reviewText(),
            !tool.readsForConversation(),
            admitted.payload()
        );
        var plan = plan(submission, action, selected);
        var context = admitted.context();
        Object pinnedDraftTarget = context.context().get("dashboardDraftTarget");
        OrchestrationPorts.Refinement refinement = null;
        if (tool == AgentTool.CREATE_DASHBOARD || tool == AgentTool.UPDATE_DASHBOARD_DRAFT) {
            var candidate = dashboards.prepare(
                plan,
                action,
                context,
                prior,
                tool,
                intent,
                submission.command().payload(),
                submission.input().token().requestId(),
                session.authorization(),
                pinnedDraftTarget,
                submission.goals()
            );
            plan = candidate.plan();
            context = candidate.context();
            refinement = candidate.refinement();
        } else if (tool == AgentTool.CREATE_DATA_SOURCE) {
            requireSourceIntegration(context, admitted.payload());
            context = payloads.admitSource(submission, context, admitted.payload());
        } else if (tool != AgentTool.CREATE_DEVICE) {
            context = withPayloadReferences(submission, context, admitted.payload());
        }
        if (DashboardSkillContract.supports(intent)) {
            candidateCheck.accept(plan, context, refinement);
        }
        authority.revalidate(context.refs(), session.authorization());
        if (
            tool == AgentTool.UPDATE_DASHBOARD_DRAFT &&
            !draftTarget
                .current(prior, pinnedDraftTarget, session.authorization())
                .equals(pinnedDraftTarget)
        ) {
            throw IntentPlans.conflict("DASHBOARD_DRAFT_VERSION_CHANGED");
        }
        // A dashboard named by ID has no earlier review to keep, so its unchanged definition is saved.
        if (prior != null && refinement != null && refinement.outcome().type().keepsBase()) {
            var kept = retained(submission);
            if (kept.isPresent()) {
                return prepared(kept.get(), submission.skill(), refinement);
            }
        }
        return save(
            submission,
            plan,
            context,
            metadata(tool, context, admitted.target(), pinnedDraftTarget, prior),
            refinement
        );
    }

    /**
     * The unchanged base stays the reviewed version. An expired base, or one of another plan, cannot be
     * confirmed in this step, so its exact definition is saved again.
     */
    private Optional<PlanStore.Stored> retained(Submission submission) {
        UUID id = submission.prior().plan().id();
        UUID plan = submission.input().state().planId();
        var owner = submission.session().owner();
        var current = reviews.find(id, owner);
        return switch (current.status()) {
            case READY -> journal.rebind(id, plan, submission.step())
                ? Optional.of(current)
                : Optional.empty();
            case SUPERSEDED -> current.expiresAt().isAfter(clock.instant()) &&
            journal.rebind(id, plan, submission.step()) &&
            reviews.reinstate(current, owner)
                ? Optional.of(current)
                : Optional.empty();
            // The step that executed it keeps the binding; this one only cites the receipt.
            case SUCCESS -> Optional.of(current);
            default -> Optional.empty();
        };
    }

    private AgentPlan plan(Submission submission, AgentAction action, AiResolvedModel selected) {
        var plan = new AgentPlan(
            UUID.randomUUID(),
            submission.session().owner().userId(),
            submission.input().currentMessage().text(),
            AssistantMessages.PREPARED_THROUGH_ASSISTANT_V2.text(),
            AssistantMessages.REVIEW_THE_RESULT_BEFORE_CONFIRMING.text(),
            List.of(AssistantProtocol.VERSION),
            List.of(action),
            clock.instant()
        );
        if (selected == null) {
            return plan;
        }
        return new AgentPlan(
            plan.id(),
            plan.userId(),
            plan.userMessage(),
            plan.summary(),
            plan.explanation(),
            plan.safetyNotes(),
            plan.actions(),
            plan.createdAt(),
            selected.provider().getProviderType().name(),
            selected.provider().getName(),
            selected.modelConfig().getModelId(),
            selected.provider().getId(),
            selected.modelConfig().getId(),
            false
        );
    }

    private void requireSourceIntegration(
        AuthorizedPlanningContext.Prepared context,
        Map<String, Object> payload
    ) {
        if (
            !authority.hslSourceAvailable() ||
            !(context.context().get("deviceSetupCapabilities") instanceof List<?> installed) ||
            !installed.contains(HslReviewTarget.PROVIDER) ||
            !HslReviewTarget.PROVIDER.equals(payload.get("provider"))
        ) {
            throw IntentPlans.reject("SOURCE_INTEGRATION_UNAVAILABLE");
        }
    }

    /** Resources named only in the payload are checked and kept with the review. */
    private AuthorizedPlanningContext.Prepared withPayloadReferences(
        Submission submission,
        AuthorizedPlanningContext.Prepared context,
        Map<String, Object> payload
    ) {
        var validated = authority.prepare(
            submission.session().user(),
            submission.session().authorization(),
            submission.input().currentMessage().text(),
            payload
        );
        if (!context.scope().equals(validated.scope())) {
            throw IntentPlans.reject("CONTEXT_SCOPE_CHANGED");
        }
        var refs = new ArrayList<>(context.refs());
        validated
            .refs()
            .stream()
            .filter(ref -> REVALIDATED_SELECTION_KINDS.contains(ref.kind()))
            .filter(ref ->
                refs
                    .stream()
                    .noneMatch(
                        existing ->
                            existing.kind() == ref.kind() &&
                            existing.resourceId().equals(ref.resourceId())
                    )
            )
            .forEach(refs::add);
        return new AuthorizedPlanningContext.Prepared(
            context.scope(),
            context.context(),
            List.copyOf(refs)
        );
    }

    private static Map<String, Object> metadata(
        AgentTool tool,
        AuthorizedPlanningContext.Prepared context,
        Optional<HslReviewTarget> checkedHsl,
        Object pinnedDraftTarget,
        PlanStore.Stored prior
    ) {
        var metadata = new LinkedHashMap<>(context.context());
        checkedHsl.ifPresent(target -> {
            metadata.put(HslReviewTarget.CREATE_MODE_FIELD, target.mode().wireValue());
            metadata.put(HslReviewTarget.CREATE_KEY_FIELD, target.vehicleKey());
        });
        if (tool == AgentTool.UPDATE_DASHBOARD_DRAFT) {
            metadata.put("dashboardDraftTarget", pinnedDraftTarget);
        }
        if (prior != null) {
            metadata.put("v2ParentReviewId", prior.plan().id().toString());
        }
        return Map.copyOf(metadata);
    }

    private OrchestrationPorts.Prepared save(
        Submission submission,
        AgentPlan plan,
        AuthorizedPlanningContext.Prepared context,
        Map<String, Object> metadata,
        OrchestrationPorts.Refinement refinement
    ) {
        var saved = reviews.save(
            plan,
            new AuthorizedPlanningContext.Prepared(
                submission.session().owner(),
                metadata,
                context.refs()
            )
        );
        journal.bind(saved.plan().id(), submission.input().state().planId(), submission.step());
        return prepared(saved, submission.skill(), refinement);
    }

    private static OrchestrationPorts.Prepared prepared(
        PlanStore.Stored saved,
        AssistantProtocol.Manifest skill,
        OrchestrationPorts.Refinement refinement
    ) {
        var review = new IntentPlans.Review(
            saved.plan().id(),
            saved.version(),
            saved.digest(),
            List.of(saved.plan().actions().getFirst().id()),
            saved.plan().actions().stream().anyMatch(AgentAction::requiresConfirmation)
        );
        var outputs = skill
            .outputs()
            .stream()
            .map(output ->
                new IntentPlans.Output(
                    output.key(),
                    output.type(),
                    review.reviewId(),
                    review.actions().getFirst(),
                    "/" + output.key(),
                    switch (output.type()) {
                        case "device-id" -> PlanningResourceKind.DEVICE;
                        case "dashboard-id" -> PlanningResourceKind.DASHBOARD;
                        case "source-id" -> PlanningResourceKind.SOURCE;
                        default -> null;
                    }
                )
            )
            .toList();
        return new OrchestrationPorts.Prepared(review, outputs, refinement);
    }

    private static String readTitle(AgentTool tool, String intent) {
        return switch (tool) {
            case READ_LATEST_TELEMETRY -> AssistantMessages.READ_LATEST_MEASUREMENT.text();
            case CHECK_CONNECTION -> AssistantMessages.CONNECTION_TITLE.text();
            case EXPLAIN_TELEMETRY_INTERVAL -> AssistantMessages.INTERVAL_REVIEW_TITLE.text();
            case LIST_ALERTS -> AlertMessages.ALERT_LIST_TITLE.text();
            case LIST_ALERT_RULES -> AlertMessages.ALERT_RULES_TITLE.text();
            case EXPLAIN_ALERT -> AlertMessages.ALERT_EXPLANATION_TITLE.text();
            case ACKNOWLEDGE_ALERT -> AlertMessages.ALERT_ACKNOWLEDGE_TITLE.text();
            case RESOLVE_ALERT -> AlertMessages.ALERT_RESOLVE_TITLE.text();
            case UPDATE_ALERT_RULE -> AlertMessages.ALERT_RULE_CHANGE_TITLE.text();
            default -> intent;
        };
    }
}
