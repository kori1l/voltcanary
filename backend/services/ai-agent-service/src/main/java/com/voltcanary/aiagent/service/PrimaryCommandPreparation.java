package com.voltcanary.aiagent.service;

import static com.voltcanary.aiagent.service.PrimaryReviewPlans.replace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts.Session;
import com.voltcanary.aiagent.port.AlertDestinationReads;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.aiagent.port.PrimaryTelemetryReads;
import com.voltcanary.aiagent.port.PrimaryReviewBindings;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Command admission and review persistence, independent of context discovery. */
final class PrimaryCommandPreparation {

    private static final Set<PlanningResourceKind> REVALIDATED_SELECTION_KINDS = Set.of(
        PlanningResourceKind.DEVICE,
        PlanningResourceKind.LOCATION,
        PlanningResourceKind.ALERT,
        PlanningResourceKind.RULE
    );

    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final IntentPlanStore plans;
    private final PlanStore reviews;
    private final AuthorizedPlanningContext authority;
    private final PrimaryDashboardReviews dashboards;
    private final PrimaryReviewBindings journal;
    private final PrimaryDeviceReads devices;
    private final DashboardDraftTarget draftTarget;
    private final PrimaryDeviceReviewGuard deviceReviewGuard;
    private final PrimaryTelemetryReads telemetry;
    private final AlertDestinationReads destinations;

    PrimaryCommandPreparation(
        ObjectMapper mapper,
        ProtocolValidator validator,
        IntentPlanStore plans,
        PlanStore reviews,
        AuthorizedPlanningContext authority,
        DashboardCompositionCompiler compositions,
        PrimaryReviewBindings journal,
        PrimaryDeviceReads devices,
        DashboardDraftTarget draftTarget,
        PrimaryTelemetryReads telemetry,
        AlertDestinationReads destinations
    ) {
        this.telemetry = telemetry;
        this.destinations = destinations;
        this.mapper = mapper;
        this.validator = validator;
        this.plans = plans;
        this.reviews = reviews;
        this.authority = authority;
        this.journal = journal;
        this.devices = devices;
        this.draftTarget = draftTarget;
        this.deviceReviewGuard = new PrimaryDeviceReviewGuard(authority, reviews);
        this.dashboards = new PrimaryDashboardReviews(
            mapper,
            validator,
            reviews,
            authority,
            compositions,
            draftTarget
        );
    }

    OrchestrationPorts.Prepared prepare(
        IntentPlans.ModelInput input,
        AssistantProtocol.Manifest skill,
        AssistantProtocol.Command command,
        Session session,
        com.voltcanary.aiagent.llm.adapter.AiResolvedModel selected,
        DashboardCandidateCheck candidateCheck,
        AuthorizedPlanningContext.Prepared context,
        PlanStore.Stored prior,
        String step,
        DashboardGoalScope goals
    ) {
        if (context == null || !context.scope().equals(session.owner())) throw IntentPlans.reject(
            "WORKFLOW_CONTEXT_MISSING"
        );
        authority.revalidate(context.refs(), session.authorization());
        var tool = skill.intentId().equals(DashboardSkillContract.REFINE)
            ? AgentTool.CREATE_DASHBOARD
            : AgentTool.valueOf(skill.intentId());
        Map<String, Object> payload = mapper.convertValue(
            command.payload(),
            new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {}
        );
        new PlanningInputGuard().inspect(payload);
        Optional<HslReviewTarget> checkedHsl = Optional.empty();
        String reviewText = AssistantMessages.REVIEW_THE_PREPARED_ACTION.text();
        if (tool == AgentTool.OPEN_TELEMETRY_WINDOW) {
            TelemetryWindowMetrics.requirePrepared(command.payload(), context.context());
        }
        if (
            tool == AgentTool.READ_LATEST_TELEMETRY ||
            tool == AgentTool.EXPLAIN_TELEMETRY_INTERVAL
        ) {
            TelemetryWindowMetrics.requireLatestPrepared(command.payload(), context.context());
        }
        if (tool == AgentTool.CREATE_DEVICE) {
            var device = new PrimaryDeviceProposal(payload, context.refs()).reviewPayload(
                (String) context.context().get("locationId")
            );
            checkedHsl = deviceReviewGuard.checkDevice(input, step, payload, device, session);
            payload = device;
        } else if (
            tool == AgentTool.CREATE_ALERT_RULE ||
            tool == AgentTool.UPDATE_ALERT_RULE ||
            tool == AgentTool.TEST_ALERT_RULE
        ) {
            var submitted = validator.parse(
                plans.request(session.owner(), input.state().planId(), input.token().requestId())
            );
            requireLegacyRuleSourceCompatibility(submitted.path("selection"));
            if (tool == AgentTool.UPDATE_ALERT_RULE) {
                requireRuleBinding(
                    input.resolvedInputs().get("ruleId"),
                    command.payload().path("ruleId")
                );
            }
            if (tool == AgentTool.CREATE_ALERT_RULE) {
                var reviewed = AlertRuleReview.prepare(payload, ruleFacts(payload, session));
                payload = reviewed.payload();
                reviewText = reviewed.text();
            }
            payload = alertRulePayload(tool, payload);
        } else if (tool == AgentTool.CREATE_SIMULATOR_CONFIG) {
            String deviceId = sourceDevice(
                input.resolvedInputs().get("deviceId"),
                command.payload().path("deviceId")
            );
            context = retainSimulatorSource(
                context,
                deviceId,
                input.resolvedInputs().get("dataSourceId"),
                command.payload().path("dataSourceId")
            );
            var source = context.refs().getLast();
            var actual = devices.source(
                UUID.fromString(deviceId),
                UUID.fromString(source.resourceId()),
                session.authorization()
            );
            if (!source.resourceId().equals(actual.path("id").asText())) throw IntentPlans.reject(
                "SIMULATOR_SOURCE_UNAVAILABLE"
            );
            payload = simulatorPayload(payload, actual.path("externalId").asText());
        } else if (tool == AgentTool.CREATE_DEMO_DEVICE) {
            payload = demoPayload(payload);
            reviewText = AssistantMessages.DEMO_DEVICE_REVIEW.text();
        }
        var action = new AgentAction(
            UUID.randomUUID(),
            tool,
            readTitle(tool, skill.intentId()),
            reviewText,
            !tool.readsForConversation(),
            payload
        );
        var plan = new AgentPlan(
            UUID.randomUUID(),
            session.owner().userId(),
            input.currentMessage().text(),
            AssistantMessages.PREPARED_THROUGH_ASSISTANT_V2.text(),
            AssistantMessages.REVIEW_THE_RESULT_BEFORE_CONFIRMING.text(),
            List.of(AssistantProtocol.VERSION),
            List.of(action),
            Instant.now()
        );
        if (selected != null) plan = new AgentPlan(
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
        Object pinnedDraftTarget = context.context().get("dashboardDraftTarget");
        OrchestrationPorts.Refinement refinement = null;
        if (tool == AgentTool.CREATE_DASHBOARD || tool == AgentTool.UPDATE_DASHBOARD_DRAFT) {
            var candidate = dashboards.prepare(
                plan,
                action,
                context,
                prior,
                tool,
                skill.intentId(),
                command.payload(),
                input.token().requestId(),
                session.authorization(),
                pinnedDraftTarget,
                goals
            );
            plan = candidate.plan();
            context = candidate.context();
            refinement = candidate.refinement();
        } else if (tool == AgentTool.CREATE_DATA_SOURCE) {
            if (
                !authority.hslSourceAvailable() ||
                !(context.context().get("deviceSetupCapabilities") instanceof List<?> installed) ||
                !installed.contains("HSL_HFP") ||
                !"HSL_HFP".equals(payload.get("provider"))
            ) throw IntentPlans.reject("SOURCE_INTEGRATION_UNAVAILABLE");
            deviceReviewGuard.checkSource(input, step, payload, session);
            String deviceId = sourceDevice(
                input.resolvedInputs().get("deviceId"),
                command.payload().path("deviceId")
            );
            var device = devices.device(UUID.fromString(deviceId), session.authorization());
            if (
                !deviceId.equals(device.path("id").asText()) ||
                !"VEHICLE".equals(device.path("type").asText()) ||
                !"ACTIVE".equals(device.path("status").asText())
            ) throw IntentPlans.reject("SOURCE_DEVICE_INCOMPATIBLE");
            context = retainSourceDevice(context, deviceId);
        } else if (tool != AgentTool.CREATE_DEVICE) {
            var validated = authority.prepare(
                session.user(),
                session.authorization(),
                input.currentMessage().text(),
                payload
            );
            if (!context.scope().equals(validated.scope())) throw IntentPlans.reject(
                "CONTEXT_SCOPE_CHANGED"
            );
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
            context = new AuthorizedPlanningContext.Prepared(
                context.scope(),
                context.context(),
                List.copyOf(refs)
            );
        }
        if (DashboardSkillContract.supports(skill.intentId())) candidateCheck.accept(
            plan,
            context,
            refinement
        );
        authority.revalidate(context.refs(), session.authorization());
        if (
            tool == AgentTool.UPDATE_DASHBOARD_DRAFT &&
            !draftTarget
                .current(prior, pinnedDraftTarget, session.authorization())
                .equals(pinnedDraftTarget)
        ) throw IntentPlans.conflict("DASHBOARD_DRAFT_VERSION_CHANGED");
        // A dashboard named by ID has no earlier review to keep, so its unchanged definition is saved.
        if (prior != null && refinement != null && refinement.outcome().type().keepsBase()) {
            var kept = retained(prior, input.state().planId(), step, session.owner());
            if (kept.isPresent()) return prepared(kept.get(), skill, refinement);
        }
        var metadata = new LinkedHashMap<>(context.context());
        checkedHsl.ifPresent(target -> {
            metadata.put(HslReviewTarget.CREATE_MODE_FIELD, target.mode().wireValue());
            metadata.put(HslReviewTarget.CREATE_KEY_FIELD, target.vehicleKey());
        });
        if (tool == AgentTool.UPDATE_DASHBOARD_DRAFT) metadata.put(
            "dashboardDraftTarget",
            pinnedDraftTarget
        );
        if (prior != null) metadata.put("v2ParentReviewId", prior.plan().id().toString());
        var saved = reviews.save(
            plan,
            new AuthorizedPlanningContext.Prepared(
                session.owner(),
                Map.copyOf(metadata),
                context.refs()
            )
        );
        journal.bind(saved.plan().id(), input.state().planId(), step);
        return prepared(saved, skill, refinement);
    }

    /**
     * The unchanged base stays the reviewed version. An expired base, or one of another plan, cannot be
     * confirmed in this step, so its exact definition is saved again.
     */
    private Optional<PlanStore.Stored> retained(
        PlanStore.Stored base,
        UUID plan,
        String step,
        AuthorizedPlanningContext.Scope owner
    ) {
        UUID id = base.plan().id();
        var current = reviews.find(id, owner);
        return switch (current.status()) {
            case READY -> journal.rebind(id, plan, step)
                ? Optional.of(current)
                : Optional.empty();
            case SUPERSEDED -> current.expiresAt().isAfter(Instant.now()) &&
                journal.rebind(id, plan, step) &&
                reviews.reinstate(current, owner)
                ? Optional.of(current)
                : Optional.empty();
            // The step that executed it keeps the binding; this one only cites the receipt.
            case SUCCESS -> Optional.of(current);
            default -> Optional.empty();
        };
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
                    output.type().equals("device-id")
                        ? PlanningResourceKind.DEVICE
                        : output.type().equals("dashboard-id")
                          ? PlanningResourceKind.DASHBOARD
                          : output.type().equals("source-id")
                            ? PlanningResourceKind.SOURCE
                            : null
                )
            )
            .toList();
        return new OrchestrationPorts.Prepared(review, outputs, refinement);
    }

    private AlertRuleReview.Facts ruleFacts(Map<String, Object> payload, Session session) {
        var channels = AlertRecipients.read(destinations.channels(session.authorization()));
        if (payload.get("deviceId") == null) return new AlertRuleReview.Facts(
            null,
            List.of(),
            channels
        );
        var device = UUID.fromString(payload.get("deviceId").toString());
        return new AlertRuleReview.Facts(
            devices.device(device, session.authorization()).path("name").asText(),
            TelemetryWindowMetrics.choices(telemetry.metrics(device, session.authorization())),
            channels
        );
    }

    private static String readTitle(AgentTool tool, String intent) {
        return switch (tool) {
            case READ_LATEST_TELEMETRY -> AssistantMessages.READ_LATEST_MEASUREMENT.text();
            case CHECK_CONNECTION -> AssistantMessages.CONNECTION_TITLE.text();
            case EXPLAIN_TELEMETRY_INTERVAL -> AssistantMessages.INTERVAL_REVIEW_TITLE.text();
            default -> intent;
        };
    }

    /** The review names the template that will run, so nothing is chosen after approval. */
    static Map<String, Object> demoPayload(Map<String, Object> proposed) {
        var reviewed = new java.util.LinkedHashMap<>(proposed);
        reviewed.put(
            "profile",
            DemoTemplate.choose(proposed.get("profile"), proposed.get("type")).name()
        );
        reviewed.put("startImmediately", !Boolean.FALSE.equals(proposed.get("startImmediately")));
        return reviewed;
    }

    static Map<String, Object> simulatorPayload(Map<String, Object> payload, String externalId) {
        if (externalId.isBlank()) throw IntentPlans.reject("SIMULATOR_SOURCE_UNAVAILABLE");
        Object proposed = payload.get("sourceId");
        if (proposed != null && !externalId.equals(proposed)) throw IntentPlans.reject(
            "SIMULATOR_EXTERNAL_ID_CHANGED"
        );
        var reviewed = new LinkedHashMap<>(payload);
        reviewed.values().removeIf(java.util.Objects::isNull);
        reviewed.put("sourceId", externalId);
        return Map.copyOf(reviewed);
    }

    static void requireRuleBinding(JsonNode boundRule, JsonNode proposedRule) {
        if (
            boundRule != null &&
            !UUID.fromString(boundRule.asText()).equals(UUID.fromString(proposedRule.asText()))
        ) {
            throw IntentPlans.reject("RULE_BINDING_CHANGED");
        }
    }

    static Map<String, Object> alertRulePayload(AgentTool tool, Map<String, Object> payload) {
        var result = new LinkedHashMap<>(payload);
        result.values().removeIf(java.util.Objects::isNull);
        Object deviceId = payload.get("deviceId");
        if (deviceId != null) {
            result.put("scopeType", "DEVICE");
            result.put("scopeId", deviceId);
        } else if (tool != AgentTool.UPDATE_ALERT_RULE) {
            result.put("scopeType", "FLEET");
        }
        return Map.copyOf(result);
    }

    static String sourceDevice(JsonNode boundDevice, JsonNode proposedDevice) {
        String deviceId = UUID.fromString(proposedDevice.asText()).toString();
        if (
            boundDevice != null &&
            !deviceId.equals(UUID.fromString(boundDevice.asText()).toString())
        ) {
            throw IntentPlans.reject("SOURCE_DEVICE_BINDING_CHANGED");
        }
        return deviceId;
    }

    static AuthorizedPlanningContext.Prepared retainSourceDevice(
        AuthorizedPlanningContext.Prepared context,
        String deviceId
    ) {
        var refs = new ArrayList<>(context.refs());
        if (
            refs
                .stream()
                .noneMatch(
                    ref ->
                        ref.kind() == PlanningResourceKind.DEVICE &&
                        deviceId.equals(ref.resourceId())
                )
        ) {
            refs.add(
                new AuthorizedPlanningContext.ResourceRef(
                    UUID.randomUUID().toString(),
                    PlanningResourceKind.DEVICE,
                    deviceId,
                    Map.of()
                )
            );
        }
        return new AuthorizedPlanningContext.Prepared(
            context.scope(),
            context.context(),
            List.copyOf(refs)
        );
    }

    static AuthorizedPlanningContext.Prepared retainSimulatorSource(
        AuthorizedPlanningContext.Prepared context,
        String deviceId,
        JsonNode boundSource,
        JsonNode proposedSource
    ) {
        String sourceId = UUID.fromString(proposedSource.asText()).toString();
        if (
            boundSource != null &&
            !sourceId.equals(UUID.fromString(boundSource.asText()).toString())
        ) {
            throw IntentPlans.reject("SIMULATOR_SOURCE_BINDING_CHANGED");
        }
        var refs = new ArrayList<>(context.refs());
        refs.add(
            new AuthorizedPlanningContext.ResourceRef(
                UUID.randomUUID().toString(),
                PlanningResourceKind.SOURCE,
                sourceId,
                Map.of("deviceId", deviceId)
            )
        );
        return new AuthorizedPlanningContext.Prepared(
            context.scope(),
            context.context(),
            List.copyOf(refs)
        );
    }

    static void requireLegacyRuleSourceCompatibility(JsonNode selection) {
        for (var selected : selection) {
            if ("sourceBinding".equals(selected.path("field").asText())) {
                throw new com.voltcanary.aiagent.orchestration.plan.StepPreparationFailure(
                    new AssistantProtocol.Diagnostic(
                        "RESOURCE",
                        "VCL_SOURCE_RULE_EXECUTION_UNAVAILABLE",
                        AssistantMessages.RULE_EXECUTION_IS_UNAVAILABLE_FOR_THE_SELECTED_VCL_BINDING.text(),
                        List.of(),
                        false
                    )
                );
            }
        }
    }
}
