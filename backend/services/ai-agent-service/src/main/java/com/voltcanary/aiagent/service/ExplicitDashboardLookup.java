package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.domain.DashboardEditScope;
import com.voltcanary.aiagent.i18n.AssistantLanguage;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/** A read result for a dashboard identifier supplied in the current message. */
public record ExplicitDashboardLookup(UUID dashboardId, Outcome outcome, String name) {
    public static final String OUTCOME_FIELD = "lookupOutcome";
    /** The step input and choice property that carry the dashboard named by the user. */
    public static final String TARGET_FIELD = "dashboardId";
    /** Distinct from a saved result's dashboard-id: only a verified lookup may supply this input. */
    public static final String TARGET_TYPE = "requested-dashboard-id";

    private static final int SINGLE_TARGET = 1;
    private static final int AMBIGUOUS_TARGET_COUNT = 2;
    private static final Pattern REFERENCE = Pattern.compile(
        AssistantLanguage.PATTERN_EXPLICIT_DASHBOARD_ID.value()
    );

    public enum Outcome {
        AVAILABLE,
        READ_ONLY,
        UNAVAILABLE,
        UNVERIFIED;

        public boolean found() {
            return this == AVAILABLE || this == READ_ONLY;
        }
    }

    public static ExplicitDashboardLookup missing(UUID dashboardId, Outcome outcome) {
        return new ExplicitDashboardLookup(dashboardId, outcome, dashboardId.toString());
    }

    public static Optional<UUID> referenceIn(String message) {
        var ids = REFERENCE.matcher(message)
            .results()
            .map(match -> UUID.fromString(match.group("id")))
            .distinct()
            .limit(AMBIGUOUS_TARGET_COUNT)
            .toList();
        return ids.size() == SINGLE_TARGET ? Optional.of(ids.getFirst()) : Optional.empty();
    }

    public AssistantProtocol.Choice evidence(ObjectMapper mapper) {
        var properties = mapper.createObjectNode().put(OUTCOME_FIELD, outcome.name());
        if (outcome == Outcome.AVAILABLE) {
            properties
                .put(TARGET_FIELD, dashboardId.toString())
                .put("requiredIntent", AgentTool.UPDATE_DASHBOARD_DRAFT.name())
                .put(DashboardEditScope.CONTEXT_FIELD, DashboardEditScope.NAME_ONLY.name());
        }
        return new AssistantProtocol.Choice(
            dashboardId.toString(),
            PlanningResourceKind.DASHBOARD.wireValue(),
            name,
            properties
        );
    }

    /** The requested dashboard could not be read, so no workflow may act on it. */
    public static boolean unresolved(JsonNode choice) {
        return outcomeOf(choice)
            .filter(outcome -> !outcome.found())
            .isPresent();
    }

    /** The requested dashboard exists and its owner lets this user edit it. */
    public static boolean editable(JsonNode choice) {
        return outcomeOf(choice).filter(Outcome.AVAILABLE::equals).isPresent();
    }

    private static Optional<Outcome> outcomeOf(JsonNode choice) {
        var value = choice.path("properties").path(OUTCOME_FIELD);
        return PlanningResourceKind.DASHBOARD.wireValue().equals(choice.path("kind").asText()) &&
            value.isTextual()
            ? Optional.of(Outcome.valueOf(value.textValue()))
            : Optional.empty();
    }
}
