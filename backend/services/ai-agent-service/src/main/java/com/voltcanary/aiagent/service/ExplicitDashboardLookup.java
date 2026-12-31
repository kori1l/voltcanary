package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.i18n.AssistantLanguage;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/** A read result for a dashboard identifier supplied in the current message. */
public record ExplicitDashboardLookup(UUID dashboardId, Outcome outcome) {
    public static final String OUTCOME_FIELD = "lookupOutcome";

    private static final int SINGLE_TARGET = 1;
    private static final int AMBIGUOUS_TARGET_COUNT = 2;
    private static final Pattern REFERENCE = Pattern.compile(
        AssistantLanguage.PATTERN_EXPLICIT_DASHBOARD_ID.value()
    );

    public enum Outcome {
        UNAVAILABLE,
        UNVERIFIED,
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
        return new AssistantProtocol.Choice(
            dashboardId.toString(),
            PlanningResourceKind.DASHBOARD.wireValue(),
            dashboardId.toString(),
            mapper.createObjectNode().put(OUTCOME_FIELD, outcome.name())
        );
    }

    public static boolean isEvidence(JsonNode choice) {
        return (
            PlanningResourceKind.DASHBOARD.wireValue().equals(choice.path("kind").asText()) &&
            choice.path("properties").hasNonNull(OUTCOME_FIELD)
        );
    }
}
