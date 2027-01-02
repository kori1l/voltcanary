package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.StepOutcome;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected;
import com.voltcanary.aiagent.orchestration.routing.ModelRouting;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.stream.StreamSupport;
import lombok.RequiredArgsConstructor;

/** Checks a proposed command against the same trusted context that prepares the review. */
@RequiredArgsConstructor
public final class PrimaryProposalCheck {

    private static final Set<String> LATEST_TELEMETRY_INTENTS = Set.of(
        AgentTool.READ_LATEST_TELEMETRY.name(),
        AgentTool.EXPLAIN_TELEMETRY_INTERVAL.name()
    );

    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final PrimaryTurnInputs turn;

    void validate(IntentPlans.ModelInput input, JsonNode response) {
        String intent = turn.intent(input);
        var outcome = StepOutcome.recognized(response.path("outcome").asText()).orElse(null);
        if (
            DashboardSkillContract.supports(intent) &&
            outcome == StepOutcome.NO_CHANGE &&
            DashboardTaskName.standaloneCommand(input.currentMessage().text()) != null
        ) {
            throw new ModelProposalRejected(
                response,
                "DASHBOARD_NAME_BINDING_CHANGED: prepare rename_dashboard using the exact name in the current user message."
            );
        }
        if (DashboardSkillContract.supports(intent) && outcome == StepOutcome.NO_CHANGE) {
            throw new ModelProposalRejected(
                response,
                "DASHBOARD_NO_CHANGE_UNPROVEN: return PREPARED with operations that state the requested final values. " +
                    "The server compares them with the accepted version and creates no duplicate when they already hold."
            );
        }
        if (outcome != StepOutcome.PREPARED) {
            return;
        }
        if (AgentTool.OPEN_TELEMETRY_WINDOW.name().equals(intent)) {
            requireMetrics(input, response, TelemetryWindowMetrics::requirePrepared);
        } else if (LATEST_TELEMETRY_INTENTS.contains(intent)) {
            requireMetrics(input, response, TelemetryWindowMetrics::requireLatestPrepared);
        } else if (choosesAlertOrRule(intent)) {
            requireAlertChoice(input, AgentTool.valueOf(intent), response);
        } else if (AgentTool.CREATE_DATA_SOURCE.name().equals(intent)) {
            requireSourceDevice(input, response);
        } else if (DashboardSkillContract.supports(intent)) {
            requireDashboard(input, intent, response);
        }
    }

    /** Some intents, such as a device list, are not tools. */
    private static boolean choosesAlertOrRule(String intent) {
        return Arrays.stream(AgentTool.values())
            .filter(AlertChoices::needed)
            .anyMatch(tool -> tool.name().equals(intent));
    }

    private void requireAlertChoice(
        IntentPlans.ModelInput input,
        AgentTool tool,
        JsonNode response
    ) {
        var payload = mapper.convertValue(
            response.at("/command/payload"),
            new TypeReference<Map<String, Object>>() {}
        );
        var context = turn.cached(input);
        try {
            AlertChoices.require(tool, payload, context == null ? Map.of() : context.context());
        } catch (IllegalArgumentException invalid) {
            throw new ModelProposalRejected(response, invalid.getMessage());
        }
    }

    private void requireMetrics(
        IntentPlans.ModelInput input,
        JsonNode response,
        BiConsumer<JsonNode, Map<String, Object>> check
    ) {
        try {
            var context = turn.cached(input);
            check.accept(
                response.at("/command/payload"),
                context == null ? Map.of() : context.context()
            );
        } catch (IllegalArgumentException invalid) {
            throw new ModelProposalRejected(response, invalid.getMessage());
        }
    }

    private static void requireSourceDevice(IntentPlans.ModelInput input, JsonNode response) {
        try {
            PrimaryCommandPayloads.sourceDevice(
                input.resolvedInputs().get("deviceId"),
                response.at("/command/payload/deviceId")
            );
        } catch (IntentPlans.Rejected rejected) {
            throw new ModelProposalRejected(
                response,
                rejected.getMessage() + ": use the deviceId supplied in contract.resolvedInputs."
            );
        }
    }

    private void requireDashboard(IntentPlans.ModelInput input, String intent, JsonNode response) {
        var context = turn.cached(input);
        if (context == null) {
            throw new ModelRouting.Stop("WORKFLOW_CONTEXT_MISSING");
        }
        requireRequestedName(input, intent, response, context);
        try {
            DashboardSkillContract.validate(
                mapper,
                validator,
                intent,
                response.at("/command/payload"),
                context.context(),
                turn.goals(input, input.token().owner())
            );
        } catch (ProtocolValidator.RegisteredViolation invalid) {
            throw new ModelProposalRejected(
                response,
                "Dashboard context schema: " + invalid.locations()
            );
        } catch (IllegalArgumentException invalid) {
            throw new ModelProposalRejected(
                response,
                "Dashboard reference validation: " + invalid.getMessage()
            );
        }
    }

    private void requireRequestedName(
        IntentPlans.ModelInput input,
        String intent,
        JsonNode response,
        AuthorizedPlanningContext.Prepared context
    ) {
        var requestedName = context.context().get("requestedDashboardName");
        if (requestedName != null || DashboardSkillContract.CREATE.equals(intent)) {
            JsonNode name =
                requestedName != null
                    ? mapper.valueToTree(requestedName)
                    : input.resolvedInputs().get("name");
            if (name != null && name.isTextual()) {
                var operations = response.at("/command/payload/operations");
                var names = StreamSupport.stream(operations.spliterator(), false)
                    .filter(operation -> "rename_dashboard".equals(operation.path("op").asText()))
                    .map(operation -> operation.path("name"))
                    .toList();
                if (!names.equals(List.of(name))) {
                    throw new ModelProposalRejected(
                        response,
                        "DASHBOARD_NAME_BINDING_CHANGED: include exactly one rename_dashboard using the exact requested dashboard name."
                    );
                }
            }
        }
    }
}
