package com.voltcanary.aiagent.orchestration.collaboration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.routing.AttemptLedger;
import com.voltcanary.aiagent.orchestration.routing.ModelRouting;
import com.voltcanary.aiagent.orchestration.routing.RoutedModelCalls;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** One model exchange of a specialist: the data it asked for, and its answer or a typed failure. */
@RequiredArgsConstructor
public final class ConsultationExchange {

    private final ConsultationPolicy policy;
    private final ConsultationContracts contracts;
    private final RoutedModelCalls calls;
    private final ObjectMapper mapper;
    private final ProtocolValidator validator;

    /** Checks the stored request for data again before anything is loaded for it. */
    void requireResponse(
        Consultations.Task task,
        Requirements.Snapshot requirements,
        Set<UUID> references
    ) {
        contracts.response(task, task.result(), requirements, references);
    }

    /** Empty while one of the requested results is unavailable. */
    Optional<List<JsonNode>> load(
        Consultations.Task task,
        ConsultationWorker.ContextReader reader
    ) {
        var results = new ArrayList<JsonNode>();
        for (var request : task.result().path("requests")) {
            var value = reader.read(task, request.deepCopy());
            if (value == null) {
                return Optional.empty();
            }
            results.add(value.deepCopy());
        }
        var loaded = List.copyOf(results);
        validator.parse(mapper.valueToTree(loaded).toString());
        return Optional.of(loaded);
    }

    /** Empty when another worker already holds the reservation of this call. */
    Optional<JsonNode> consult(
        AttemptLedger.Turn turn,
        ConsultationWorker.Route route,
        CollaborationStore.State state,
        Consultations.Task task,
        ConsultationWorker.Evidence evidence,
        List<JsonNode> loaded
    ) {
        try {
            var childResults = policy.childResults(
                state.consultations(),
                task,
                state.requirements(),
                evidence.versions(),
                evidence.authorityEpoch()
            );
            return Optional.of(
                calls.consult(
                    turn,
                    route.policy(),
                    route.selection(),
                    contracts,
                    task,
                    state.requirements(),
                    evidence.inputs(),
                    childResults,
                    loaded,
                    evidence.references(),
                    route.availability(),
                    route.correlation(),
                    route.adapter()
                )
            );
        } catch (ModelRouting.Stop stopped) {
            // A concurrent duplicate has no authority to finish somebody else's in-flight reservation.
            if (stopped.getMessage().startsWith("CALL_ALREADY_RESERVED:")) {
                return Optional.empty();
            }
            if (Set.of("CALL_ID_CONFLICT", "POLICY_CONFLICT").contains(stopped.getMessage())) {
                throw stopped;
            }
            return Optional.of(
                failure(
                    task,
                    stopped.getMessage(),
                    stopped.getMessage().equals("PROVIDER_UNCERTAIN")
                        ? ConsultationRetry.UNKNOWN_OUTCOME
                        : ConsultationRetry.NEVER
                )
            );
        } catch (IllegalArgumentException rejected) {
            return Optional.of(
                failure(task, "CONSULTATION_PROPOSAL_INVALID", ConsultationRetry.NEVER)
            );
        }
    }

    JsonNode failure(Consultations.Task task, String code, ConsultationRetry retry) {
        var assignment = task.assignment();
        return mapper
            .createObjectNode()
            .put("taskId", task.id().toString())
            .put("attemptId", assignment.attemptId().toString())
            .put("requirementsRevision", assignment.requirementsRevision())
            .put("readSetDigest", assignment.reads().digest())
            .put("outcome", ConsultationOutcome.FAILURE.name())
            .put("code", code)
            .put("retryClass", retry.name());
    }
}
