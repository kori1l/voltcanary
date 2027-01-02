package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.domain.DashboardCompositionLimits;
import com.voltcanary.aiagent.domain.DashboardEditScope;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts.Session;
import com.voltcanary.aiagent.port.AlertDestinationReads;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.aiagent.port.PrimaryTelemetryReads;
import com.voltcanary.aiagent.port.TraceStatus;
import com.voltcanary.aiagent.trace.AssistantTrace;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/** Builds the authorized context of one step from the selection, the resolved inputs and the base review. */
@RequiredArgsConstructor
public final class PrimaryWorkflowContexts {

    private static final String METRIC_CHOICES = "telemetryMetricChoices";
    private static final Set<String> TELEMETRY_INTENTS = Set.of(
        AgentTool.OPEN_TELEMETRY_WINDOW.name(),
        AgentTool.READ_LATEST_TELEMETRY.name(),
        AgentTool.EXPLAIN_TELEMETRY_INTERVAL.name()
    );

    private static final Set<String> ALERT_INTENTS = Arrays.stream(AgentTool.values())
        .filter(AlertChoices::needed)
        .map(AgentTool::name)
        .collect(Collectors.toUnmodifiableSet());

    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final PrimaryTurnInputs turn;
    private final AuthorizedPlanningContext authority;
    private final DashboardPlanningContext dashboards;
    private final DashboardDraftTarget draftTarget;
    private final PrimaryTelemetryReads telemetry;
    private final AlertDestinationReads destinations;
    private final PrimaryDeviceReads devices;
    private final AlertChoices alerts;

    AuthorizedPlanningContext.Prepared build(
        IntentPlans.ModelInput input,
        Session session,
        JsonNode arguments
    ) {
        if (!authority.scope(session.user(), session.authorization()).equals(session.owner())) {
            throw IntentPlans.reject("CONTEXT_SCOPE_CHANGED");
        }
        var values = new LinkedHashMap<String, Object>();
        var submitted = validator.read(
            "turnSubmit",
            turn.submitted(input, session),
            AssistantProtocol.TurnSubmit.class
        );
        var selected = new ArrayList<String>();
        for (var item : submitted.selection()) {
            if (item.field().equals("deviceId")) {
                selected.add(UUID.fromString(item.ref()).toString());
            } else if (
                List.of("locationId", AlertChoices.ALERT_ID, "sourceId", "name").contains(
                    item.field()
                )
            ) {
                values.put(item.field(), item.ref());
            }
        }
        input
            .resolvedInputs()
            .forEach((key, value) -> values.put(key, mapper.convertValue(value, Object.class)));
        String intent = turn.intent(input);
        PlanStore.Stored base = turn.base(input, session);
        if (intent.equals(DashboardSkillContract.CREATE) && dashboardBase(base)) {
            if (submitted.selectedReviewId() != null) {
                throw IntentPlans.reject("DASHBOARD_BASE_REQUIRES_EDIT_SKILL");
            }
            base = null; // A new creation never inherits the ambient dashboard review.
        }
        retainPreviousIntent(base, values, selected);
        var issued = issuedDevices(input);
        chooseDevices(input, session, arguments, intent, issued, values, selected);
        if (!selected.isEmpty()) {
            values.put("deviceIds", selected.stream().distinct().toList());
        }
        if (!issued.isEmpty()) {
            var offered = new LinkedHashMap<String, String>();
            issued.forEach((ref, device) -> offered.putIfAbsent(device, ref));
            values.put(DashboardPlanningContext.OFFERED_DEVICE_REFS, offered);
        }
        if (DashboardSkillContract.supports(intent)) {
            return dashboardContext(input, session, arguments, intent, base, values);
        }
        return ownerContext(input, session, arguments, intent, values, selected);
    }

    private static void retainPreviousIntent(
        PlanStore.Stored base,
        Map<String, Object> values,
        List<String> selected
    ) {
        if (
            base != null &&
            base.plan().actions().size() == DashboardReviewPolicy.ACTION_COUNT &&
            base.plan().actions().getFirst().parameters().get("prepareIntent") instanceof
                Map<?, ?> previous
        ) {
            values.put("previousDashboardIntent", previous);
            if (previous.get("name") instanceof String name) {
                values.putIfAbsent("name", name);
            }
            if (selected.isEmpty() && previous.get("deviceIds") instanceof List<?> ids) {
                ids.forEach(id -> selected.add(id.toString()));
            }
        }
    }

    private void chooseDevices(
        IntentPlans.ModelInput input,
        Session session,
        JsonNode arguments,
        String intent,
        Map<String, String> issued,
        Map<String, Object> values,
        List<String> selected
    ) {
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
            if (DashboardSkillContract.supports(intent) && devicesLoaded(input)) {
                loaded.addAll(issued.values());
            }
            loaded.addAll(requested);
            selected.addAll(
                loaded.size() > DashboardCompositionLimits.MAX_DEVICES ? requested : loaded
            );
        } else if (selected.isEmpty()) {
            selected.addAll(turn.selectedDevices(input, session));
        }
    }

    private AuthorizedPlanningContext.Prepared dashboardContext(
        IntentPlans.ModelInput input,
        Session session,
        JsonNode arguments,
        String intent,
        PlanStore.Stored base,
        Map<String, Object> values
    ) {
        boolean dashboardBase = dashboardBase(base);
        if (intent.equals(DashboardSkillContract.CREATE) && dashboardBase) {
            throw IntentPlans.reject("DASHBOARD_BASE_REQUIRES_EDIT_SKILL");
        }
        if (
            intent.equals(DashboardSkillContract.REFINE) &&
            (!dashboardBase ||
                DashboardEditAvailability.of(
                    base.plan().actions().getFirst().tool(),
                    base.status()
                ) != DashboardEditAvailability.PREVIEW_REFINEMENT)
        ) {
            throw IntentPlans.reject("UNEXECUTED_DASHBOARD_REVIEW_REQUIRED");
        }
        if (
            intent.equals(DashboardSkillContract.UPDATE) &&
            !dashboardBase &&
            (base == null || DashboardReviewPolicy.dashboardReview(base))
        ) {
            return nameOnly(input, session, base);
        }
        Map<String, Object> target = intent.equals(DashboardSkillContract.UPDATE)
            ? draftTarget.load(base, session.authorization())
            : null;
        var initial = new LinkedHashMap<String, Object>();
        if (values.get("name") instanceof String name) {
            initial.put("name", name);
        }
        var context = dashboards.enrich(
            new AuthorizedPlanningContext.Prepared(session.owner(), Map.copyOf(initial), List.of()),
            values,
            session.authorization()
        );
        var compact = new LinkedHashMap<>(context.context());
        if (arguments.has("deviceIds")) {
            compact.putIfAbsent("dashboardDataChoices", List.of());
        }
        DashboardOperationContext.compact(compact);
        String requestedName = DashboardTaskName.standaloneCommand(input.currentMessage().text());
        if (requestedName != null) {
            compact.put("requestedDashboardName", requestedName);
        }
        compact.put("dashboardPlanningProtocol", DashboardOperationProtocol.VERSION);
        compact.put("dashboardTurnId", input.token().requestId().toString());
        if (target != null) {
            compact.put("dashboardDraftTarget", target);
        }
        return new AuthorizedPlanningContext.Prepared(
            session.owner(),
            Map.copyOf(compact),
            context.refs()
        );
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
        if (requestedName != null) {
            context.put("requestedDashboardName", requestedName);
        }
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
            if (names.size() == DashboardCompositionLimits.MAX_DEVICES) {
                break;
            }
            try {
                names.add(
                    devices
                        .device(UUID.fromString(id.asText()), authorization)
                        .path("name")
                        .asText(id.asText())
                );
            } catch (ApplicationFailure unavailable) {
                AssistantTrace.event(
                    "SELECTION",
                    TraceStatus.OBSERVED,
                    "DASHBOARD_DEVICE_LABEL_UNAVAILABLE",
                    Map.of("deviceId", id.asText())
                );
            }
        }
        return List.copyOf(names);
    }

    private AuthorizedPlanningContext.Prepared ownerContext(
        IntentPlans.ModelInput input,
        Session session,
        JsonNode arguments,
        String intent,
        Map<String, Object> values,
        List<String> selected
    ) {
        if (selected.size() == 1) {
            values.putIfAbsent("deviceId", selected.getFirst());
        }
        var prepared = authority.prepare(
            session.user(),
            session.authorization(),
            input.currentMessage().text(),
            values
        );
        var context = new LinkedHashMap<>(prepared.context());
        if (TELEMETRY_INTENTS.contains(intent) && selected.size() == 1) {
            context.put("telemetryDeviceId", selected.getFirst());
            context.put(METRIC_CHOICES, metricChoices(selected.getFirst(), session));
        } else if (AgentTool.CREATE_ALERT_RULE.name().equals(intent)) {
            context.put(
                AlertRecipients.CONTEXT_KEY,
                AlertRecipients.choices(
                    AlertRecipients.read(destinations.channels(session.authorization()))
                )
            );
            if (selected.size() == 1) {
                context.put(METRIC_CHOICES, metricChoices(selected.getFirst(), session));
            }
        } else if (ALERT_INTENTS.contains(intent)) {
            var tool = AgentTool.valueOf(intent);
            context.putAll(
                alerts.load(
                    tool,
                    arguments.has("deviceIds")
                        ? selected.stream().map(UUID::fromString).distinct().toList()
                        : List.of(),
                    values.get(AlertChoices.selection(tool)),
                    session.authorization()
                )
            );
        } else {
            return prepared;
        }
        return new AuthorizedPlanningContext.Prepared(
            prepared.scope(),
            Map.copyOf(context),
            prepared.refs()
        );
    }

    private List<Map<String, String>> metricChoices(String device, Session session) {
        return TelemetryWindowMetrics.choices(
            telemetry.metrics(UUID.fromString(device), session.authorization())
        );
    }

    /** Device IDs behind the references this step was shown; the model never sees the IDs themselves. */
    private Map<String, String> issuedDevices(IntentPlans.ModelInput input) {
        var context = turn.cached(input);
        var devices = new LinkedHashMap<String, String>();
        if (context != null) {
            for (var ref : context.refs()) {
                if (ref.kind() == PlanningResourceKind.DEVICE) {
                    devices.put(ref.ref(), ref.resourceId());
                }
            }
        }
        return devices;
    }

    private boolean devicesLoaded(IntentPlans.ModelInput input) {
        var context = turn.cached(input);
        return context != null && context.context().containsKey("dashboardDataChoices");
    }

    private static boolean dashboardBase(PlanStore.Stored base) {
        return (
            base != null &&
            DashboardReviewPolicy.dashboardReview(base) &&
            base.plan().actions().getFirst().parameters().containsKey("prepareIntent")
        );
    }
}
