package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.domain.DashboardCompositionLimits;
import com.voltcanary.aiagent.domain.DashboardEditScope;
import com.voltcanary.aiagent.domain.ExplicitDashboardLookup;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.context.ContextLoaderIds;
import com.voltcanary.aiagent.orchestration.context.ContextSources;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.FocusOrigin;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.contract.StepOutcome;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts.Session;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.aiagent.port.PrimaryReviewBindings;
import com.voltcanary.aiagent.port.WorkflowContextStore;
import com.voltcanary.aiagent.trace.AssistantTrace;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.web.server.ResponseStatusException;

/** Typed preparation and authorized resource reads, without provider calls or domain mutations. */
public final class PrimaryDomainPreparation
    implements PrimaryDomain, OrchestrationPorts.CommandReviews
{

    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final IntentPlanStore plans;
    private final PlanStore reviews;
    private final AuthorizedPlanningContext authority;
    private final DashboardPlanningContext dashboards;
    private final DashboardCompositionCompiler compositions;
    private final PrimaryReviewBindings journal;
    private final WorkflowContextStore contexts;
    private final PrimaryDeviceReads devices;
    private final com.voltcanary.aiagent.port.PrimaryTelemetryReads telemetry;
    private final com.voltcanary.aiagent.port.AlertDestinationReads destinations;
    private final DashboardDraftTarget draftTarget;
    private final PrimaryCommandPreparation commands;

    public PrimaryDomainPreparation(
        ObjectMapper mapper,
        ProtocolValidator validator,
        IntentPlanStore plans,
        PlanStore reviews,
        AuthorizedPlanningContext authority,
        DashboardPlanningContext dashboards,
        DashboardCompositionCompiler compositions,
        PrimaryReviewBindings journal,
        WorkflowContextStore contexts,
        PrimaryDeviceReads devices,
        DashboardDraftTarget draftTarget,
        com.voltcanary.aiagent.port.PrimaryTelemetryReads telemetry,
        com.voltcanary.aiagent.port.AlertDestinationReads destinations
    ) {
        this.destinations = destinations;
        this.mapper = mapper;
        this.validator = validator;
        this.plans = plans;
        this.reviews = reviews;
        this.authority = authority;
        this.dashboards = dashboards;
        this.compositions = compositions;
        this.journal = journal;
        this.contexts = contexts;
        this.devices = devices;
        this.telemetry = telemetry;
        this.draftTarget = draftTarget;
        this.commands = new PrimaryCommandPreparation(
            mapper,
            validator,
            plans,
            reviews,
            authority,
            compositions,
            journal,
            devices,
            draftTarget,
            telemetry,
            destinations
        );
    }

    @Override
    public String id() {
        return ContextLoaderIds.WORKFLOW_CONTEXT;
    }

    @Override
    public boolean includesBaseReview(IntentPlans.ModelInput input) {
        return (
            !input.state().step(step(input)).intentId().equals(DashboardSkillContract.CREATE) &&
            ReviewSubject.requestedDashboard(input).isEmpty()
        );
    }

    @Override
    public List<AssistantProtocol.Choice> plannerChoices(
        IntentPlans.ModelInput input,
        Session session
    ) {
        var selected = selectedDevices(input, session);
        var result = new ArrayList<AssistantProtocol.Choice>();
        var requested = authority
            .dashboardLookup(input.currentMessage().text(), session.authorization())
            .orElse(null);
        var subject = subjectFor(requested, input, session);
        if (requested != null && subject.isEmpty()) result.add(requested.evidence(mapper));
        for (String id : selected) {
            var device = devices.device(UUID.fromString(id), session.authorization());
            var properties = mapper
                .createObjectNode()
                .put("deviceId", id)
                .put("selection", "UI_CONTEXT");
            String name = device.path("name").asText(id);
            if (name.length() > 255) throw IntentPlans.reject("RESOURCE_LABEL_EXCEEDS_LIMIT");
            result.add(new AssistantProtocol.Choice(id, "device", name, properties));
        }
        subject.ifPresent(result::add);
        return List.copyOf(result);
    }

    /**
     * A dashboard named by ID outranks the ambient one. The accepted review stays the subject only
     * when it belongs to that same dashboard, because it allows more than a rename.
     */
    private Optional<AssistantProtocol.Choice> subjectFor(
        ExplicitDashboardLookup requested,
        IntentPlans.ModelInput input,
        Session session
    ) {
        if (requested == null) return dashboardSubject(input, session);
        if (!requested.outcome().found()) return Optional.empty();
        try {
            return dashboardSubject(input, session).filter(choice ->
                requested
                    .dashboardId()
                    .toString()
                    .equals(
                        choice
                            .properties()
                            .at("/draftTarget/" + DashboardDraftTarget.DASHBOARD_ID)
                            .asText()
                    )
            );
        } catch (IntentPlans.Rejected | ResponseStatusException unavailable) {
            AssistantTrace.event(
                "SELECTION",
                "OBSERVED",
                "AMBIENT_DASHBOARD_UNAVAILABLE",
                Map.of("dashboardId", requested.dashboardId().toString())
            );
            return Optional.empty();
        }
    }

    private Optional<AssistantProtocol.Choice> dashboardSubject(
        IntentPlans.ModelInput input,
        Session session
    ) {
        String selectedReviewId = selectedReviewId(input, session);
        var subject = ReviewSubject.forPlanner(selectedReviewId, input.state()).orElse(null);
        if (subject == null) return Optional.empty();
        try {
            var review = review(subject, session);
            if (!dashboardReview(review)) return Optional.empty();
            return Optional.of(dashboardChoice(review, subject, session));
        } catch (IntentPlans.Rejected | ResponseStatusException unavailable) {
            // Nobody selected this result, so its drift must not block another workflow. A draft edit
            // still reads the same base during preparation and reports the owner's exact conflict.
            if (subject.origin() != FocusOrigin.RECENT_RESULT) throw unavailable;
            AssistantTrace.event(
                "SELECTION",
                "OBSERVED",
                "RECENT_DASHBOARD_UNAVAILABLE",
                Map.of("reviewId", subject.reviewId().toString())
            );
            return Optional.empty();
        }
    }

    private AssistantProtocol.Choice dashboardChoice(
        PlanStore.Stored review,
        ReviewSubject subject,
        Session session
    ) {
        var action = review.plan().actions().getFirst();
        String id = review.plan().id().toString();
        String name = mapper.valueToTree(action.parameters()).at("/definition/name").asText();
        boolean explicitBase = subject.origin() == FocusOrigin.USER_SELECTION;
        var availability = DashboardEditAvailability.of(action.tool(), review.status());
        var properties = mapper
            .createObjectNode()
            .put("reviewId", id)
            .put("reviewStatus", review.status().name())
            .put("resourceType", "DASHBOARD")
            .put("name", name)
            .put("explicitBase", explicitBase)
            .put("subjectOrigin", subject.origin().name());
        if (availability == DashboardEditAvailability.DRAFT_UPDATE) properties.set(
            "draftTarget",
            mapper.valueToTree(draftTarget.load(review, session.authorization()))
        );
        availability.requiredIntent().ifPresent(intent -> properties.put("requiredIntent", intent));
        var unavailable = properties.putArray("unavailableIntents");
        availability.unavailableIntents().forEach(unavailable::add);
        if (explicitBase) unavailable.add(DashboardSkillContract.CREATE);
        return new AssistantProtocol.Choice(
            id,
            "dashboard-review",
            name.isBlank() ? "Selected dashboard review" : name,
            properties
        );
    }

    private List<String> selectedDevices(IntentPlans.ModelInput input, Session session) {
        // Selection is structured persisted input, never a semantic extraction from dialogue.
        var rows = contexts.recentSelections(session.owner(), input.state().conversationId());
        for (var row : rows) {
            var selected = new ArrayList<String>();
            for (var item : row) {
                if (item.field().equals("deviceId")) selected.add(
                    UUID.fromString(item.ref()).toString()
                );
            }
            if (selected.size() > 20) throw IntentPlans.reject("SELECTED_DEVICE_LIMIT");
            if (!selected.isEmpty()) return selected.stream().distinct().toList();
        }
        if (rows.size() == 100) throw IntentPlans.reject("SELECTION_HISTORY_REQUIRES_NARROWING");
        return List.of();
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
        var context = build(input, session, arguments);
        save(input, context);
        return page(input, session, context);
    }

    @Override
    public AssistantProtocol.LoadedContext read(IntentPlans.ModelInput input, Session session) {
        var stored = cached(input);
        var context = stored == null ? build(input, session, mapper.createObjectNode()) : stored;
        authority.revalidate(context.refs(), session.authorization());
        save(input, context);
        var page = page(input, session, context);
        return new AssistantProtocol.LoadedContext(
            id(),
            page.snapshotId(),
            page.asOf().toString(),
            com.voltcanary.aiagent.orchestration.contract.ContextCompleteness.COMPLETE,
            null,
            page.data()
        );
    }

    /** Device IDs behind the references this step was shown; the model never sees the IDs themselves. */
    private Map<String, String> issuedDevices(IntentPlans.ModelInput input) {
        var context = cached(input);
        var devices = new LinkedHashMap<String, String>();
        if (context != null) for (var ref : context.refs())
            if (ref.kind() == PlanningResourceKind.DEVICE) devices.put(ref.ref(), ref.resourceId());
        return devices;
    }

    private boolean devicesLoaded(IntentPlans.ModelInput input) {
        var context = cached(input);
        return context != null && context.context().containsKey("dashboardDataChoices");
    }

    private ContextSources.Page page(
        IntentPlans.ModelInput input,
        Session session,
        AuthorizedPlanningContext.Prepared context
    ) {
        String intent = input.state().step(step(input)).intentId();
        var data = mapper.createObjectNode();
        data.set("context", mapper.valueToTree(context.context()));
        data.set(
            "operationSchema",
            DashboardSkillContract.supports(intent)
                ? DashboardSkillContract.schema(
                      mapper,
                      intent,
                      context.context(),
                      goals(input, session.owner())
                  )
                : mapper.createObjectNode()
        );
        return new ContextSources.Page(
            SkillRegistry.digest(data.toString()),
            Instant.now(),
            data,
            null
        );
    }

    /** Goals change with a replan, so they are read from the plan and never cached with the context. */
    private DashboardGoalScope goals(
        IntentPlans.ModelInput input,
        AuthorizedPlanningContext.Scope owner
    ) {
        return DashboardGoalScope.of(
            input.state(),
            step(input),
            plans.sourceMessages(owner, input.state().conversationId())
        );
    }

    private String step(IntentPlans.ModelInput input) {
        return input
            .state()
            .steps()
            .stream()
            .filter(item -> item.status() == StepStatus.PREPARING)
            .findFirst()
            .orElseThrow()
            .stepId();
    }

    private AuthorizedPlanningContext.Prepared build(
        IntentPlans.ModelInput input,
        Session session,
        JsonNode arguments
    ) {
        if (
            !authority.scope(session.user(), session.authorization()).equals(session.owner())
        ) throw IntentPlans.reject("CONTEXT_SCOPE_CHANGED");
        var values = new LinkedHashMap<String, Object>();
        var turn = validator.read(
            "turnSubmit",
            validator.parse(
                plans.request(session.owner(), input.state().planId(), input.token().requestId())
            ),
            AssistantProtocol.TurnSubmit.class
        );
        var selected = new ArrayList<String>();
        for (var item : turn.selection()) {
            if (item.field().equals("deviceId")) selected.add(
                UUID.fromString(item.ref()).toString()
            );
            else if (
                List.of("locationId", "alertId", "sourceId", "name").contains(item.field())
            ) values.put(item.field(), item.ref());
        }
        input
            .resolvedInputs()
            .forEach((key, value) -> values.put(key, mapper.convertValue(value, Object.class)));
        String intent = input.state().step(step(input)).intentId();
        PlanStore.Stored base = base(input, session);
        if (intent.equals(DashboardSkillContract.CREATE) && dashboardBase(base)) {
            if (turn.selectedReviewId() != null) throw IntentPlans.reject(
                "DASHBOARD_BASE_REQUIRES_EDIT_SKILL"
            );
            base = null; // A new creation never inherits the ambient dashboard review.
        }
        if (
            base != null &&
            base.plan().actions().size() == DashboardReviewPolicy.ACTION_COUNT &&
            base.plan().actions().getFirst().parameters().get("prepareIntent") instanceof
                Map<?, ?> previous
        ) {
            values.put("previousDashboardIntent", previous);
            if (previous.get("name") instanceof String name) values.putIfAbsent("name", name);
            if (selected.isEmpty() && previous.get("deviceIds") instanceof List<?> ids) ids.forEach(
                id -> selected.add(id.toString())
            );
        }
        var issued = issuedDevices(input);
        if (input.resolvedInputs().containsKey("deviceIds")) {
            selected.clear();
            input
                .resolvedInputs()
                .get("deviceIds")
                .forEach(value -> selected.add(UUID.fromString(value.asText()).toString()));
        } else if (input.resolvedInputs().containsKey("deviceId")) {
            selected.clear();
            selected.add(UUID.fromString(String.valueOf(values.get("deviceId"))).toString());
        } else if (arguments.has("deviceIds")) {
            selected.clear();
            var requested = new LinkedHashSet<String>();
            arguments.path("deviceIds").forEach(value -> {
                String device = UUID.fromString(value.asText()).toString();
                requested.add(issued.getOrDefault(device, device));
            });
            var loaded = new LinkedHashSet<String>();
            if (DashboardSkillContract.supports(intent) && devicesLoaded(input)) loaded.addAll(
                issued.values()
            );
            loaded.addAll(requested);
            selected.addAll(
                loaded.size() > DashboardCompositionLimits.MAX_DEVICES ? requested : loaded
            );
        } else if (selected.isEmpty()) {
            selected.addAll(selectedDevices(input, session));
        }
        if (!selected.isEmpty()) values.put("deviceIds", selected.stream().distinct().toList());
        if (!issued.isEmpty()) {
            var offered = new LinkedHashMap<String, String>();
            issued.forEach((ref, device) -> offered.putIfAbsent(device, ref));
            values.put(DashboardPlanningContext.OFFERED_DEVICE_REFS, offered);
        }
        if (DashboardSkillContract.supports(intent)) {
            boolean dashboardBase = dashboardBase(base);
            if (
                intent.equals(DashboardSkillContract.CREATE) && dashboardBase
            ) throw IntentPlans.reject("DASHBOARD_BASE_REQUIRES_EDIT_SKILL");
            if (
                intent.equals(DashboardSkillContract.REFINE) &&
                (!dashboardBase ||
                    DashboardEditAvailability.of(
                        base.plan().actions().getFirst().tool(),
                        base.status()
                    ) != DashboardEditAvailability.PREVIEW_REFINEMENT)
            ) throw IntentPlans.reject("UNEXECUTED_DASHBOARD_REVIEW_REQUIRED");
            if (
                intent.equals(DashboardSkillContract.UPDATE) &&
                !dashboardBase &&
                (base == null || dashboardReview(base))
            ) return nameOnly(input, session, base);
            Map<String, Object> target = intent.equals(DashboardSkillContract.UPDATE)
                ? draftTarget.load(base, session.authorization())
                : null;
            var initial = new LinkedHashMap<String, Object>();
            if (values.get("name") instanceof String name) initial.put("name", name);
            var context = dashboards.enrich(
                new AuthorizedPlanningContext.Prepared(
                    session.owner(),
                    Map.copyOf(initial),
                    List.of()
                ),
                values,
                session.authorization()
            );
            var compact = new LinkedHashMap<>(context.context());
            if (arguments.has("deviceIds")) compact.putIfAbsent("dashboardDataChoices", List.of());
            DashboardOperationContext.compact(compact);
            String requestedName = DashboardTaskName.standaloneCommand(
                input.currentMessage().text()
            );
            if (requestedName != null) compact.put("requestedDashboardName", requestedName);
            compact.put("dashboardPlanningProtocol", DashboardOperationProtocol.VERSION);
            compact.put("dashboardTurnId", input.token().requestId().toString());
            if (target != null) compact.put("dashboardDraftTarget", target);
            return new AuthorizedPlanningContext.Prepared(
                session.owner(),
                Map.copyOf(compact),
                context.refs()
            );
        }
        if (selected.size() == 1) values.putIfAbsent("deviceId", selected.getFirst());
        var prepared = authority.prepare(
            session.user(),
            session.authorization(),
            input.currentMessage().text(),
            values
        );
        if (
            Set.of(
                AgentTool.OPEN_TELEMETRY_WINDOW.name(),
                AgentTool.READ_LATEST_TELEMETRY.name(),
                AgentTool.EXPLAIN_TELEMETRY_INTERVAL.name()
            ).contains(intent) &&
            selected.size() == 1
        ) {
            var context = new LinkedHashMap<>(prepared.context());
            context.put("telemetryDeviceId", selected.getFirst());
            context.put(
                "telemetryMetricChoices",
                TelemetryWindowMetrics.choices(
                    telemetry.metrics(UUID.fromString(selected.getFirst()), session.authorization())
                )
            );
            return new AuthorizedPlanningContext.Prepared(
                prepared.scope(),
                Map.copyOf(context),
                prepared.refs()
            );
        }
        if (AgentTool.CREATE_ALERT_RULE.name().equals(intent)) {
            var context = new LinkedHashMap<>(prepared.context());
            context.put(
                AlertRecipients.CONTEXT_KEY,
                AlertRecipients.choices(
                    AlertRecipients.read(destinations.channels(session.authorization()))
                )
            );
            if (selected.size() == 1) context.put(
                "telemetryMetricChoices",
                TelemetryWindowMetrics.choices(
                    telemetry.metrics(UUID.fromString(selected.getFirst()), session.authorization())
                )
            );
            return new AuthorizedPlanningContext.Prepared(
                prepared.scope(),
                Map.copyOf(context),
                prepared.refs()
            );
        }
        return prepared;
    }

    /**
     * The dashboard was named by ID, or its last review came from such an edit. The composition that
     * would rebuild its widgets is unknown, so the step may change only the name.
     */
    private AuthorizedPlanningContext.Prepared nameOnly(
        IntentPlans.ModelInput input,
        Session session,
        PlanStore.Stored base
    ) {
        String requested = ReviewSubject.requestedDashboard(input).orElse(null);
        String dashboardId =
            requested != null
                ? requested
                : String.valueOf(
                      draftTarget
                          .load(base, session.authorization())
                          .get(DashboardDraftTarget.DASHBOARD_ID)
                  );
        var draft = draftTarget.read(dashboardId, session.authorization());
        String name = draft.definition().path("name").asText();
        var context = new LinkedHashMap<String, Object>();
        context.put(DashboardEditScope.CONTEXT_FIELD, DashboardEditScope.NAME_ONLY.name());
        context.put("currentDashboardName", name);
        context.put("dashboardDraftTarget", draft.target());
        context.put("dashboardPlanningProtocol", DashboardOperationProtocol.VERSION);
        context.put("dashboardTurnId", input.token().requestId().toString());
        context.put(
            PrimaryDashboardReviews.DEVICE_NAMES,
            deviceNames(draft.definition(), session.authorization())
        );
        String requestedName = DashboardTaskName.standaloneCommand(input.currentMessage().text());
        if (requestedName != null) context.put("requestedDashboardName", requestedName);
        return new AuthorizedPlanningContext.Prepared(
            session.owner(),
            Map.copyOf(context),
            List.of(
                new AuthorizedPlanningContext.ResourceRef(
                    ExplicitDashboardLookup.TARGET_FIELD,
                    PlanningResourceKind.DASHBOARD,
                    dashboardId,
                    Map.of("name", name)
                )
            )
        );
    }

    /** Labels for the preview only. A device that this user cannot read does not block a rename. */
    private List<String> deviceNames(JsonNode definition, String authorization) {
        var names = new ArrayList<String>();
        for (var id : definition.at("/defaultContext/scope/deviceIds")) {
            if (names.size() == DashboardCompositionLimits.MAX_DEVICES) break;
            try {
                names.add(
                    devices
                        .device(UUID.fromString(id.asText()), authorization)
                        .path("name")
                        .asText(id.asText())
                );
            } catch (ResponseStatusException unavailable) {
                AssistantTrace.event(
                    "SELECTION",
                    "OBSERVED",
                    "DASHBOARD_DEVICE_LABEL_UNAVAILABLE",
                    Map.of("deviceId", id.asText())
                );
            }
        }
        return List.copyOf(names);
    }

    private boolean dashboardBase(PlanStore.Stored base) {
        return (
            base != null &&
            dashboardReview(base) &&
            base.plan().actions().getFirst().parameters().containsKey("prepareIntent")
        );
    }

    private boolean dashboardReview(PlanStore.Stored review) {
        return (
            review.plan().actions().size() == DashboardReviewPolicy.ACTION_COUNT &&
            List.of(AgentTool.CREATE_DASHBOARD, AgentTool.UPDATE_DASHBOARD_DRAFT).contains(
                review.plan().actions().getFirst().tool()
            )
        );
    }

    /** Same trusted context/schema is used for model output validation and domain preparation. */
    public void validateProposal(IntentPlans.ModelInput input, JsonNode response) {
        String intent = input.state().step(step(input)).intentId();
        var outcome = StepOutcome.recognized(response.path("outcome").asText()).orElse(null);
        if (
            DashboardSkillContract.supports(intent) &&
            outcome == StepOutcome.NO_CHANGE &&
            DashboardTaskName.standaloneCommand(input.currentMessage().text()) != null
        ) {
            throw new com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected(
                response,
                "DASHBOARD_NAME_BINDING_CHANGED: prepare rename_dashboard using the exact name in the current user message."
            );
        }
        if (DashboardSkillContract.supports(intent) && outcome == StepOutcome.NO_CHANGE) {
            throw new com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected(
                response,
                "DASHBOARD_NO_CHANGE_UNPROVEN: return PREPARED with operations that state the requested final values. " +
                    "The server compares them with the accepted version and creates no duplicate when they already hold."
            );
        }
        if (outcome != StepOutcome.PREPARED) return;
        if (AgentTool.OPEN_TELEMETRY_WINDOW.name().equals(intent)) {
            try {
                var context = cached(input);
                TelemetryWindowMetrics.requirePrepared(
                    response.at("/command/payload"),
                    context == null ? Map.of() : context.context()
                );
            } catch (IllegalArgumentException invalid) {
                throw new com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected(
                    response,
                    invalid.getMessage()
                );
            }
            return;
        }
        if (
            AgentTool.READ_LATEST_TELEMETRY.name().equals(intent) ||
            AgentTool.EXPLAIN_TELEMETRY_INTERVAL.name().equals(intent)
        ) {
            try {
                var context = cached(input);
                TelemetryWindowMetrics.requireLatestPrepared(
                    response.at("/command/payload"),
                    context == null ? Map.of() : context.context()
                );
            } catch (IllegalArgumentException invalid) {
                throw new com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected(
                    response,
                    invalid.getMessage()
                );
            }
            return;
        }
        if (AgentTool.CREATE_DATA_SOURCE.name().equals(intent)) {
            try {
                PrimaryCommandPreparation.sourceDevice(
                    input.resolvedInputs().get("deviceId"),
                    response.at("/command/payload/deviceId")
                );
            } catch (IntentPlans.Rejected rejected) {
                throw new com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected(
                    response,
                    rejected.getMessage() +
                        ": use the deviceId supplied in contract.resolvedInputs."
                );
            }
            return;
        }
        if (!DashboardSkillContract.supports(intent)) return;
        var context = cached(input);
        if (
            context == null
        ) throw new com.voltcanary.aiagent.orchestration.routing.ModelRouting.Stop(
            "WORKFLOW_CONTEXT_MISSING"
        );
        var requestedName = context.context().get("requestedDashboardName");
        if (requestedName != null || DashboardSkillContract.CREATE.equals(intent)) {
            JsonNode name =
                requestedName != null
                    ? mapper.valueToTree(requestedName)
                    : input.resolvedInputs().get("name");
            if (name != null && name.isTextual()) {
                var operations = response.at("/command/payload/operations");
                var names = java.util.stream.StreamSupport.stream(operations.spliterator(), false)
                    .filter(operation -> "rename_dashboard".equals(operation.path("op").asText()))
                    .map(operation -> operation.path("name"))
                    .toList();
                if (!names.equals(List.of(name))) {
                    throw new com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected(
                        response,
                        "DASHBOARD_NAME_BINDING_CHANGED: include exactly one rename_dashboard using the exact requested dashboard name."
                    );
                }
            }
        }
        try {
            DashboardSkillContract.validate(
                mapper,
                validator,
                intent,
                response.at("/command/payload"),
                context.context(),
                goals(input, input.token().owner())
            );
        } catch (ProtocolValidator.RegisteredViolation invalid) {
            throw new com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected(
                response,
                "Dashboard context schema: " + invalid.locations()
            );
        } catch (IllegalArgumentException invalid) {
            throw new com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected(
                response,
                "Dashboard reference validation: " + invalid.getMessage()
            );
        }
    }

    private PlanStore.Stored base(IntentPlans.ModelInput input, Session session) {
        if (ReviewSubject.requestedDashboard(input).isPresent()) return null;
        return ReviewSubject.forStep(selectedReviewId(input, session), input.state())
            .map(subject -> review(subject, session))
            .orElse(null);
    }

    private PlanStore.Stored review(ReviewSubject subject, Session session) {
        var value = reviews.find(subject.reviewId(), session.owner());
        authority.revalidate(value.refs(), session.authorization());
        return value;
    }

    private String selectedReviewId(IntentPlans.ModelInput input, Session session) {
        return validator
            .parse(
                plans.request(session.owner(), input.state().planId(), input.token().requestId())
            )
            .path("selectedReviewId")
            .asText(null);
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
        com.voltcanary.aiagent.llm.adapter.AiResolvedModel selected
    ) {
        return prepare(
            input,
            skill,
            command,
            session,
            selected,
            (candidate, context, refinement) -> {}
        );
    }

    public OrchestrationPorts.Prepared prepare(
        IntentPlans.ModelInput input,
        AssistantProtocol.Manifest skill,
        AssistantProtocol.Command command,
        Session session,
        com.voltcanary.aiagent.llm.adapter.AiResolvedModel selected,
        DashboardCandidateCheck candidateCheck
    ) {
        try {
            return prepareChecked(input, skill, command, session, selected, candidateCheck);
        } catch (DashboardPreparationRejected rejected) {
            throw new com.voltcanary.aiagent.orchestration.plan.StepPreparationFailure(
                new AssistantProtocol.Diagnostic(
                    rejected.category(),
                    rejected.code(),
                    com.voltcanary.aiagent.conversation.ConversationRedaction.text(
                        rejected.getMessage()
                    ),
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
        com.voltcanary.aiagent.llm.adapter.AiResolvedModel selected,
        DashboardCandidateCheck candidateCheck
    ) {
        return commands.prepare(
            input,
            skill,
            command,
            session,
            selected,
            candidateCheck,
            cached(input),
            skill.intentId().equals(DashboardSkillContract.CREATE) ? null : base(input, session),
            step(input),
            goals(input, session.owner())
        );
    }

    private AuthorizedPlanningContext.Prepared cached(IntentPlans.ModelInput input) {
        return contexts
            .load(input.state().planId(), input.token().requestId(), step(input))
            .orElse(null);
    }

    private void save(IntentPlans.ModelInput input, AuthorizedPlanningContext.Prepared context) {
        contexts.save(input.state().planId(), input.token().requestId(), step(input), context);
    }
}
