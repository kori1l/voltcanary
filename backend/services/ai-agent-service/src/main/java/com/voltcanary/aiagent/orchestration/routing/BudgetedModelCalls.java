package com.voltcanary.aiagent.orchestration.routing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.voltcanary.aiagent.json.StableOrder;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Usage;
import com.voltcanary.aiagent.orchestration.contract.ModelAttemptStatus;
import com.voltcanary.aiagent.orchestration.contract.ModelOutputMode;
import com.voltcanary.aiagent.orchestration.contract.PlannerDecision;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.contract.StepOutcome;
import com.voltcanary.aiagent.port.AssistantTraceRecorder;
import com.voltcanary.aiagent.port.TraceStatus;
import com.voltcanary.aiagent.trace.AssistantTrace;
import com.voltcanary.aiagent.trace.LocalModelCapture;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;

/** One exchange per reservation. A correction/continuation must return through this same boundary. */
@RequiredArgsConstructor
public final class BudgetedModelCalls {

    private static final int MAX_FAILURE_CAUSES = 6;
    private static final int MAX_REPORTED_STEP_COUNT = 128;
    private static final int MAX_REPORTED_OPERATION_COUNT = 128;

    public record Reply(
        ModelOutputMode outputMode,
        String proposalJson,
        Usage usage,
        String completionCode
    ) {
        public Reply(ModelOutputMode outputMode, String proposalJson, Usage usage) {
            this(outputMode, proposalJson, usage, null);
        }
    }

    @FunctionalInterface
    public interface SingleExchange {
        Reply send(
            String completeSerializedBody,
            ModelRouting.Route route,
            long timeoutMillis
        ) throws Exception;

        default Reply send(
            String body,
            ModelRouting.Route route,
            long timeoutMillis,
            DispatchPermit permit
        ) throws Exception {
            permit.consume();
            return send(body, route, timeoutMillis);
        }

        /** Pure wire lowering before canonical validation; stored successful replies are already canonical. */
        default JsonNode normalize(JsonNode proposal, String completeSerializedBody) {
            return proposal;
        }
    }

    private final AttemptLedger ledger;
    private final ProtocolValidator validator;
    private final AssistantTraceRecorder traces;

    public JsonNode call(
        AttemptLedger.Turn turn,
        AttemptLedger.Attempt attempt,
        String completeSerializedBody,
        String responseDefinition,
        AssistantTraceRecorder.Correlation correlation,
        SingleExchange exchange,
        Consumer<JsonNode> registeredContractCheck
    ) {
        return call(
            turn,
            attempt,
            completeSerializedBody,
            responseDefinition,
            correlation,
            exchange,
            registeredContractCheck,
            () -> {}
        );
    }

    JsonNode call(
        AttemptLedger.Turn turn,
        AttemptLedger.Attempt attempt,
        String completeSerializedBody,
        String responseDefinition,
        AssistantTraceRecorder.Correlation correlation,
        SingleExchange exchange,
        Consumer<JsonNode> registeredContractCheck,
        Runnable verifyAccess
    ) {
        requireMatchingRequest(turn, attempt, completeSerializedBody, correlation);
        verifyAccess.run();
        var receipt = ledger.reserve(turn, attempt);
        if (!receipt.newlyReserved()) {
            if (
                receipt.status() == ModelAttemptStatus.SUCCEEDED && receipt.responseJson() != null
            ) {
                var result = validator.parse(receipt.responseJson());
                validator.validate(responseDefinition, result);
                registeredContractCheck.accept(result);
                return result;
            }
            throw new ModelRouting.Stop("CALL_ALREADY_RESERVED:" + receipt.status());
        }
        var details = details(attempt);
        begin(turn, attempt, correlation, details, verifyAccess);
        long started = System.nanoTime();
        AssistantTrace.modelAttempt(attempt.callId());
        var localCapture = LocalModelCapture.current();
        Usage actual = null;
        boolean finished = false;
        boolean dispatched = false;
        try {
            long timeout = ledger.remainingTimeMillis(turn);
            dispatched = true;
            Reply reply = exchange.send(
                completeSerializedBody,
                attempt.route(),
                timeout,
                new DispatchPermit(attempt.requestDigest(), timeout)
            );
            if (reply.outputMode() != attempt.route().candidate().outputMode().modelCallMode()) {
                throw new ModelRouting.Stop("OUTPUT_MODE_MISMATCH");
            }
            actual = usage(attempt, reply);
            if (reply.completionCode() != null) {
                throw new ModelRouting.Stop(reply.completionCode());
            }
            requireWithinReservation(attempt, actual);
            var proposal = proposal(
                reply,
                completeSerializedBody,
                responseDefinition,
                exchange,
                registeredContractCheck,
                localCapture
            );
            ledger.finish(
                turn,
                attempt.callId(),
                ModelAttemptOutcome.SUCCEEDED,
                actual,
                proposal.toString()
            );
            finished = true;
            var outcome = usageDetails(details, actual);
            outcome(correlation, attempt, TraceStatus.SUCCEEDED, null, started, outcome);
            return proposal;
        } catch (Exception failure) {
            if (!finished) {
                // Unknown transport completion retains the full reservation. Never repeat an uncertain call.
                ModelAttemptOutcome state =
                    failure instanceof IllegalArgumentException ||
                    failure instanceof ModelRouting.Stop
                        ? ModelAttemptOutcome.FAILED
                        : ModelAttemptOutcome.UNCERTAIN;
                if (dispatched) {
                    ledger.finish(turn, attempt.callId(), state, actual, null);
                } else {
                    ledger.abandon(turn, attempt.callId());
                }
                var diagnosed = StableOrder.copy(details);
                diagnosed.put("failureTypes", failureTypes(failure));
                var failedDetails = usageDetails(diagnosed, actual);
                if (failure instanceof ModelProposalRejected rejected) {
                    localCapture.ifPresent(capture ->
                        capture.write(
                            LocalModelCapture.Part.VALIDATION_REJECTION,
                            rejected.diagnostic()
                        )
                    );
                    failedDetails.put("validation", rejected.diagnostic());
                    failedDetails.put("proposalShape", proposalShape(rejected.proposal()));
                }
                outcome(
                    correlation,
                    attempt,
                    state == ModelAttemptOutcome.UNCERTAIN
                        ? TraceStatus.UNKNOWN
                        : TraceStatus.FAILED,
                    failureCode(failure),
                    started,
                    failedDetails
                );
            }
            if (failure instanceof ModelRouting.Stop stop) {
                throw stop;
            }
            if (failure instanceof IllegalArgumentException invalid) {
                throw invalid;
            }
            throw new ModelRouting.Stop("PROVIDER_UNCERTAIN");
        }
    }

    static List<String> failureTypes(Throwable failure) {
        var names = new ArrayList<String>();
        var seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        for (
            Throwable cause = failure;
            cause != null && names.size() < MAX_FAILURE_CAUSES && seen.add(cause);
            cause = cause.getCause()
        ) {
            names.add(cause.getClass().getSimpleName());
        }
        return List.copyOf(names);
    }

    private static Map<String, Object> proposalShape(JsonNode proposal) {
        var result = new LinkedHashMap<String, Object>();
        result.put("jsonObject", proposal.isObject());
        result.put("hasQuestion", proposal.hasNonNull("question"));
        result.put("hasCommand", proposal.hasNonNull("command"));
        result.put("stepCount", Math.min(MAX_REPORTED_STEP_COUNT, proposal.path("steps").size()));
        result.put(
            "operationCount",
            Math.min(
                MAX_REPORTED_OPERATION_COUNT,
                proposal.at("/command/payload/operations").size()
            )
        );
        PlannerDecision.recognized(proposal.path("decision").asText()).ifPresent(decision ->
            result.put("decision", decision.name())
        );
        StepOutcome.recognized(proposal.path("outcome").asText()).ifPresent(outcome ->
            result.put("outcome", outcome.name())
        );
        return result;
    }

    private static Map<String, Object> details(AttemptLedger.Attempt attempt) {
        var details = new LinkedHashMap<String, Object>();
        details.put("callId", attempt.callId());
        details.put("phase", attempt.phase().name());
        details.put("purpose", attempt.purpose().name());
        details.put("stepId", attempt.stepId());
        details.put("policyId", attempt.policyId());
        details.put("policyVersion", attempt.policyVersion());
        details.put("skillVersion", attempt.skillVersion());
        details.put("schemaVersion", attempt.schemaVersion());
        details.put("outputMode", attempt.route().candidate().outputMode().name());
        details.put("projectionVersion", StrictOutputProjection.VERSION);
        details.put("contextVersion", attempt.contextVersion());
        details.put("contextBytes", attempt.route().size().bytes());
        details.put("estimatedInputTokens", attempt.route().size().inputTokens());
        details.put("sizePrecision", attempt.route().size().precision().name());
        details.put("reservedOutputTokens", attempt.route().size().outputTokens());
        details.put("reservedCostMicros", attempt.route().costMicros());
        details.put("routeReason", attempt.route().reason().name());
        details.put("providerId", attempt.route().candidate().providerId());
        details.put("modelConfigId", attempt.route().candidate().modelConfigId());
        details.put("priceSnapshotId", attempt.route().candidate().priceSnapshotId());
        return details;
    }

    private static void requireMatchingRequest(
        AttemptLedger.Turn turn,
        AttemptLedger.Attempt attempt,
        String completeSerializedBody,
        AssistantTraceRecorder.Correlation correlation
    ) {
        if (
            !correlation.owner().equals(turn.owner()) ||
            !correlation.conversationId().equals(turn.conversationId()) ||
            !correlation.turnId().equals(turn.turnId())
        ) {
            throw new ModelRouting.Stop("TRACE_SCOPE_MISMATCH");
        }
        if (!SkillRegistry.digest(completeSerializedBody).equals(attempt.requestDigest())) {
            throw new ModelRouting.Stop("REQUEST_DIGEST_MISMATCH");
        }
        long bodyBytes = completeSerializedBody.getBytes(StandardCharsets.UTF_8).length;
        if (
            bodyBytes != attempt.route().size().bytes() ||
            attempt.route().size().inputTokens() < bodyBytes
        ) {
            throw new ModelRouting.Stop("REQUEST_SIZE_MISMATCH");
        }
    }

    /** Records the reservation and the start; without both records nothing is sent to the provider. */
    private void begin(
        AttemptLedger.Turn turn,
        AttemptLedger.Attempt attempt,
        AssistantTraceRecorder.Correlation correlation,
        Map<String, Object> details,
        Runnable verifyAccess
    ) {
        // Required persistent start; trace failure cannot permit network I/O.
        try {
            traces.append(
                correlation,
                attempt.callId(),
                "BUDGET",
                TraceStatus.RESERVED,
                null,
                null,
                details
            );
        } catch (RuntimeException failure) {
            ledger.abandon(turn, attempt.callId());
            throw failure;
        }
        try {
            verifyAccess.run();
        } catch (RuntimeException denied) {
            ledger.abandon(turn, attempt.callId());
            traces.append(
                correlation,
                attempt.callId(),
                "BUDGET",
                TraceStatus.FAILED,
                "DISPATCH_ACCESS_DENIED",
                null,
                details
            );
            throw denied;
        }
        try {
            traces.append(
                correlation,
                attempt.callId(),
                "MODEL_CALL",
                TraceStatus.STARTED,
                null,
                null,
                details
            );
        } catch (RuntimeException failure) {
            ledger.abandon(turn, attempt.callId());
            throw failure;
        }
    }

    private static Usage usage(AttemptLedger.Attempt attempt, Reply reply) {
        if (attempt.route().price() != null) {
            return ModelRouting.reconcile(attempt.route().price(), reply.usage());
        }
        return reply.usage() == null
            ? null
            : new Usage(
                  reply.usage().inputTokens(),
                  reply.usage().cachedInputTokens(),
                  reply.usage().outputTokens(),
                  reply.usage().reasoningTokens(),
                  null
              );
    }

    private static void requireWithinReservation(AttemptLedger.Attempt attempt, Usage actual) {
        if (actual == null || actual.costMicros() == null) {
            return;
        }
        long output = actual.outputTokens();
        if (!attempt.route().price().reasoningIncludedInOutput()) {
            output = Math.addExact(output, actual.reasoningTokens());
        }
        if (
            actual.inputTokens() > attempt.route().size().inputTokens() ||
            output > attempt.route().size().outputTokens() ||
            actual.costMicros() > attempt.route().costMicros()
        ) {
            throw new ModelRouting.Stop("RESERVATION_EXCEEDED");
        }
    }

    private JsonNode proposal(
        Reply reply,
        String completeSerializedBody,
        String responseDefinition,
        SingleExchange exchange,
        Consumer<JsonNode> registeredContractCheck,
        Optional<LocalModelCapture> localCapture
    ) {
        JsonNode proposal;
        try {
            proposal = validator.parse(reply.proposalJson());
        } catch (IllegalArgumentException invalid) {
            if (
                reply.proposalJson() == null ||
                reply.proposalJson().getBytes(StandardCharsets.UTF_8).length >
                    ProtocolValidator.MAX_BYTES
            ) {
                throw invalid;
            }
            throw new ModelProposalRejected(
                TextNode.valueOf(reply.proposalJson()),
                responseDefinition +
                    ": INVALID_JSON; return exactly one complete JSON object without prose or Markdown, preserving the original request."
            );
        }
        try {
            proposal = exchange.normalize(proposal, completeSerializedBody);
            if (localCapture.isPresent()) {
                localCapture
                    .get()
                    .write(LocalModelCapture.Part.VALIDATOR_INPUT, proposal.toString());
            }
            validator.validate(responseDefinition, proposal);
            registeredContractCheck.accept(proposal);
        } catch (IllegalArgumentException invalid) {
            if (invalid instanceof ModelProposalRejected rejected) {
                throw rejected;
            }
            String diagnostic =
                invalid instanceof ProtocolValidator.RegisteredViolation registered
                    ? "registered schema: " + registered.locations()
                    : validator.violations(responseDefinition, proposal);
            if (diagnostic.isEmpty()) {
                diagnostic = Set.of(
                    "UNKNOWN_QUESTION_FIELD",
                    "UNKNOWN_COMMAND_SCHEMA",
                    "UNKNOWN_LOADER",
                    "UNKNOWN_OR_UNAVAILABLE_INTENT"
                ).contains(String.valueOf(invalid.getMessage()))
                    ? invalid.getMessage()
                    : "REGISTERED_CONTRACT_VIOLATION";
            }
            throw new ModelProposalRejected(proposal, responseDefinition + ": " + diagnostic);
        }
        return proposal;
    }

    private static Map<String, Object> usageDetails(Map<String, Object> details, Usage actual) {
        var described = StableOrder.copy(details);
        described.put("usage", actual == null ? UsageKnowledge.UNKNOWN.name() : actual);
        described.put("costStatus", costStatus(actual).name());
        return described;
    }

    private static UsageKnowledge costStatus(Usage actual) {
        return actual == null || actual.costMicros() == null
            ? UsageKnowledge.UNKNOWN
            : UsageKnowledge.PRICED;
    }

    private void outcome(
        AssistantTraceRecorder.Correlation correlation,
        AttemptLedger.Attempt attempt,
        TraceStatus status,
        String code,
        long started,
        Map<String, Object> details
    ) {
        try {
            traces.append(
                correlation,
                attempt.callId(),
                "MODEL_CALL",
                status,
                code,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started),
                details
            );
            traces.append(
                correlation,
                attempt.callId(),
                "BUDGET",
                TraceStatus.RECONCILED,
                code,
                null,
                details
            );
        } catch (RuntimeException unavailable) {
            // Durable ledger outcome survives a diagnostic outage; an unfinished trace start is recoverable.
        }
    }

    private static String failureCode(Throwable failure) {
        if (failure instanceof ModelRouting.Stop) {
            return failure.getMessage();
        }
        return failure instanceof ModelProposalRejected
            ? "MODEL_PROPOSAL_CONTRACT_INVALID"
            : "PROVIDER_OR_CONTRACT_FAILURE";
    }
}
