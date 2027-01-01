package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.FocusOrigin;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts.Session;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.aiagent.port.TraceStatus;
import com.voltcanary.aiagent.trace.AssistantTrace;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Resources the planner may refer to: a named dashboard, the selected devices and the selected review. */
@RequiredArgsConstructor
public final class PrimaryPlannerChoices {

    private static final int MAX_RESOURCE_LABEL_CHARACTERS = 255;

    private final ObjectMapper mapper;
    private final PrimaryTurnInputs turn;
    private final AuthorizedPlanningContext authority;
    private final PrimaryDeviceReads devices;
    private final DashboardDraftTarget draftTarget;

    List<AssistantProtocol.Choice> choices(IntentPlans.ModelInput input, Session session) {
        var selected = turn.selectedDevices(input, session);
        var result = new ArrayList<AssistantProtocol.Choice>();
        var requested = authority
            .dashboardLookup(input.currentMessage().text(), session.authorization())
            .orElse(null);
        var subject = subjectFor(requested, input, session);
        if (requested != null && subject.isEmpty()) {
            result.add(requested.evidence(mapper));
        }
        for (String id : selected) {
            result.add(deviceChoice(id, session));
        }
        subject.ifPresent(result::add);
        return List.copyOf(result);
    }

    private AssistantProtocol.Choice deviceChoice(String id, Session session) {
        var device = devices.device(UUID.fromString(id), session.authorization());
        var properties = mapper
            .createObjectNode()
            .put("deviceId", id)
            .put("selection", "UI_CONTEXT");
        String name = device.path("name").asText(id);
        if (name.length() > MAX_RESOURCE_LABEL_CHARACTERS) {
            throw IntentPlans.reject("RESOURCE_LABEL_EXCEEDS_LIMIT");
        }
        return new AssistantProtocol.Choice(id, "device", name, properties);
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
        if (requested == null) {
            return dashboardSubject(input, session);
        }
        if (!requested.outcome().found()) {
            return Optional.empty();
        }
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
        } catch (IntentPlans.Rejected | ApplicationFailure unavailable) {
            AssistantTrace.event(
                "SELECTION",
                TraceStatus.OBSERVED,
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
        String selectedReviewId = turn.selectedReviewId(input, session);
        var subject = ReviewSubject.forPlanner(selectedReviewId, input.state()).orElse(null);
        if (subject == null) {
            return Optional.empty();
        }
        try {
            var review = turn.review(subject, session);
            if (!DashboardReviewPolicy.dashboardReview(review)) {
                return Optional.empty();
            }
            return Optional.of(dashboardChoice(review, subject, session));
        } catch (IntentPlans.Rejected | ApplicationFailure unavailable) {
            // Nobody selected this result, so its drift must not block another workflow. A draft edit
            // still reads the same base during preparation and reports the owner's exact conflict.
            if (subject.origin() != FocusOrigin.RECENT_RESULT) {
                throw unavailable;
            }
            AssistantTrace.event(
                "SELECTION",
                TraceStatus.OBSERVED,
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
        if (availability == DashboardEditAvailability.DRAFT_UPDATE) {
            properties.set(
                "draftTarget",
                mapper.valueToTree(draftTarget.load(review, session.authorization()))
            );
        }
        availability.requiredIntent().ifPresent(intent -> properties.put("requiredIntent", intent));
        var unavailable = properties.putArray("unavailableIntents");
        availability.unavailableIntents().forEach(unavailable::add);
        if (explicitBase) {
            unavailable.add(DashboardSkillContract.CREATE);
        }
        return new AssistantProtocol.Choice(
            id,
            "dashboard-review",
            name.isBlank() ? "Selected dashboard review" : name,
            properties
        );
    }
}
