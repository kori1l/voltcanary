package com.voltcanary.aiagent.adapter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.collaboration.CollaborationStore;
import com.voltcanary.aiagent.orchestration.collaboration.PrivateKnowledge;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Candidate;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.RoutingPolicy;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Usage;
import com.voltcanary.aiagent.orchestration.contract.ModelAttemptOutputMode;
import com.voltcanary.aiagent.orchestration.contract.ModelAttemptPhase;
import com.voltcanary.aiagent.orchestration.contract.ModelAttemptPurpose;
import com.voltcanary.aiagent.orchestration.contract.ModelAttemptStatus;
import com.voltcanary.aiagent.orchestration.contract.ModelRouteReason;
import com.voltcanary.aiagent.orchestration.contract.RequestSizePrecision;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.routing.AttemptLedger;
import com.voltcanary.aiagent.orchestration.routing.ModelAttemptOutcome;
import com.voltcanary.aiagent.orchestration.routing.ModelRouting;
import com.voltcanary.aiagent.orchestration.routing.UsageKnowledge;
import com.voltcanary.aiagent.trace.AssistantTrace;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

public final class BudgetedEmbedding {

    private static final int MAX_QUERY_CHARACTERS = 4096;
    private static final int MIN_SEARCH_RESULTS = 1;
    private static final int MAX_SEARCH_RESULTS = 80;
    private static final int QUERY_VECTOR_COUNT = 1;
    private static final long ESTIMATED_INPUT_OVERHEAD_TOKENS = 4096L;
    private static final long EMBEDDING_OUTPUT_TOKENS = 0L;

    private BudgetedEmbedding() {}

    public static PrivateKnowledge.Selection searchPrivateKnowledge(
        ObjectMapper mapper,
        PrivateKnowledge knowledge,
        CollaborationStore collaboration,
        IntentPlans.Token token,
        long requirementsRevision,
        Set<UUID> corpusRefs,
        UUID generation,
        String modelIdentity,
        Function<List<String>, List<float[]>> embed,
        AttemptLedger ledger,
        RoutingPolicy policy,
        String stepId,
        UUID parentCall,
        String query,
        int limit
    ) {
        var turn = new AttemptLedger.Turn(
            token.owner(),
            token.conversationId(),
            token.planId(),
            token.requestId()
        );
        return knowledge.select(collaboration, token, requirementsRevision, corpusRefs, scope -> {
            if (!knowledge.authorizeCorpora(scope).equals(scope.corpusIds())) {
                throw new ModelRouting.Stop("KNOWLEDGE_CORPUS_ACCESS_CHANGED");
            }
            return searchPrivateKnowledge(
                mapper,
                knowledge,
                scope,
                generation,
                modelIdentity,
                embed,
                ledger,
                turn,
                policy,
                stepId,
                parentCall,
                query,
                limit
            );
        });
    }

    public static List<PrivateKnowledge.Hit> searchPrivateKnowledge(
        ObjectMapper mapper,
        PrivateKnowledge knowledge,
        PrivateKnowledge.Scope scope,
        UUID generation,
        String modelIdentity,
        Function<List<String>, List<float[]>> embed,
        AttemptLedger ledger,
        AttemptLedger.Turn turn,
        RoutingPolicy policy,
        String stepId,
        UUID parentCall,
        String query,
        int limit
    ) {
        if (
            !scope.accountId().equals(turn.owner().accountId()) ||
            !scope.principalId().equals(turn.owner().userId())
        ) {
            throw new ModelRouting.Stop("KNOWLEDGE_SCOPE_MISMATCH");
        }
        if (
            query.isBlank() ||
            query.length() > MAX_QUERY_CHARACTERS ||
            limit < MIN_SEARCH_RESULTS ||
            limit > MAX_SEARCH_RESULTS
        ) {
            throw new ModelRouting.Stop("INVALID_KNOWLEDGE_SEARCH");
        }
        if (scope.corpusIds().isEmpty()) return List.of();
        String version = "private-knowledge-v1:" + generation;
        String context =
            "private-knowledge:" +
            SkillRegistry.digest(scope.corpusIds().stream().sorted().toList().toString());
        UUID scopedCall = UUID.nameUUIDFromBytes(
            (parentCall + ":" + version + ":" + context).getBytes(StandardCharsets.UTF_8)
        );
        var vectors = exchange(
            mapper,
            modelIdentity,
            version,
            context,
            embed,
            ledger,
            turn,
            policy,
            stepId,
            scopedCall,
            ModelAttemptPurpose.KNOWLEDGE_QUERY_EMBEDDING,
            List.of(query)
        );
        if (
            vectors.size() != QUERY_VECTOR_COUNT || vectors.getFirst() == null
        ) throw new ModelRouting.Stop("EMBEDDING_RECEIPT_INVALID");
        return knowledge.searchHybrid(scope, query, generation, vectors.getFirst(), limit);
    }

    static List<float[]> exchange(
        ObjectMapper mapper,
        String identity,
        String version,
        String context,
        Function<List<String>, List<float[]>> embed,
        AttemptLedger ledger,
        AttemptLedger.Turn turn,
        RoutingPolicy policy,
        String stepId,
        UUID parentCall,
        ModelAttemptPurpose purpose,
        List<String> texts
    ) {
        String body = mapper.valueToTree(texts).toString();
        String digest = SkillRegistry.digest(identity + ":" + body);
        UUID call = UUID.nameUUIDFromBytes(
            (parentCall + ":" + purpose.name() + ":" + digest).getBytes(StandardCharsets.UTF_8)
        );
        var route = route(identity, body, policy);
        var attempt = new AttemptLedger.Attempt(
            call,
            ModelAttemptPhase.EMBEDDING,
            stepId,
            digest,
            policy.policyId(),
            policy.policyVersion(),
            version,
            AssistantProtocol.VERSION,
            context,
            route,
            purpose
        );
        var reservation = ledger.reserve(turn, attempt);
        if (!reservation.newlyReserved()) {
            return replayed(mapper, reservation);
        }
        var unknownUsage = new Usage(null, null, null, null, null);
        List<float[]> vectors;
        AssistantTrace.Step trace = null;
        try {
            ledger.remainingTimeMillis(turn);
            trace = trace(call, identity, purpose, route);
            vectors = embed.apply(texts);
        } catch (RuntimeException failure) {
            if (trace != null) {
                trace.failure(
                    "EMBEDDING_OUTCOME_UNKNOWN",
                    Map.of("usage", UsageKnowledge.UNKNOWN.name())
                );
                trace.close();
            }
            ledger.finish(
                turn,
                call,
                trace == null ? ModelAttemptOutcome.FAILED : ModelAttemptOutcome.UNCERTAIN,
                unknownUsage,
                null
            );
            throw failure;
        }
        try (var span = trace) {
            ledger.finish(
                turn,
                call,
                ModelAttemptOutcome.SUCCEEDED,
                unknownUsage,
                mapper.valueToTree(vectors).toString()
            );
            span.success(Map.of("usage", UsageKnowledge.UNKNOWN.name()));
        } catch (ModelRouting.Stop stopped) {
            if ("LATE_RESULT".equals(stopped.getMessage())) ledger.finish(
                turn,
                call,
                ModelAttemptOutcome.UNCERTAIN,
                unknownUsage,
                null
            );
            throw stopped;
        }
        return vectors;
    }

    private static ModelRouting.Route route(String identity, String body, RoutingPolicy policy) {
        long bytes = body.getBytes(StandardCharsets.UTF_8).length;
        var size = new ModelRouting.Size(
            bytes + ESTIMATED_INPUT_OVERHEAD_TOKENS,
            EMBEDDING_OUTPUT_TOKENS,
            bytes,
            RequestSizePrecision.ESTIMATED
        );
        var candidate = new ModelRouting.ReservedCandidate(
            "deployment-embedding",
            identity,
            null,
            size.inputTokens(),
            size.inputTokens(),
            EMBEDDING_OUTPUT_TOKENS,
            ModelAttemptOutputMode.EMBEDDING,
            null
        );
        if (policy.unknownCostUpperBoundMicros() == null) throw new ModelRouting.Stop(
            "EMBEDDING_COST_BOUND_REQUIRED"
        );
        return new ModelRouting.Route(
            candidate,
            size,
            policy.unknownCostUpperBoundMicros(),
            null,
            ModelRouteReason.DEPLOYMENT_EMBEDDING
        );
    }

    private static List<float[]> replayed(ObjectMapper mapper, AttemptLedger.Receipt reservation) {
        if (reservation.status() != ModelAttemptStatus.SUCCEEDED) throw new ModelRouting.Stop(
            "EMBEDDING_REPLAY_UNAVAILABLE"
        );
        try {
            return mapper.readValue(
                reservation.responseJson(),
                new TypeReference<List<float[]>>() {}
            );
        } catch (JsonProcessingException invalid) {
            throw new ModelRouting.Stop("EMBEDDING_RECEIPT_INVALID");
        }
    }

    private static AssistantTrace.Step trace(
        UUID call,
        String identity,
        ModelAttemptPurpose purpose,
        ModelRouting.Route route
    ) {
        return AssistantTrace.start(
            "MODEL_CALL",
            Map.of(
                "callId",
                call.toString(),
                "phase",
                ModelAttemptPhase.EMBEDDING.name(),
                "purpose",
                purpose.name(),
                "modelConfigId",
                identity,
                "outputMode",
                ModelAttemptOutputMode.EMBEDDING.name(),
                "estimatedInputTokens",
                route.size().inputTokens(),
                "reservedOutputTokens",
                route.size().outputTokens(),
                "reservedCostMicros",
                route.costMicros()
            )
        );
    }
}
