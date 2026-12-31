package com.voltcanary.aiagent.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.adapter.springai.DashboardProposalTools;
import com.voltcanary.aiagent.adapter.springai.ReviewedProposalTool;
import com.voltcanary.aiagent.domain.ModelRunStatus;
import com.voltcanary.aiagent.llm.AiResolvedModel;
import com.voltcanary.aiagent.llm.adapter.AiAgentModelRunRecorder;
import com.voltcanary.aiagent.orchestration.context.BoundedSkillRequests;
import com.voltcanary.aiagent.orchestration.context.ContextLoaderIds;
import com.voltcanary.aiagent.orchestration.contract.ModelCallPhase;
import com.voltcanary.aiagent.orchestration.contract.ModelOutputMode;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.routing.BudgetedModelCalls;
import com.voltcanary.aiagent.orchestration.routing.DispatchPermit;
import com.voltcanary.aiagent.orchestration.routing.ModelRouting;
import com.voltcanary.aiagent.orchestration.routing.RoutedModelCalls;
import com.voltcanary.aiagent.orchestration.routing.StrictOutputProjection;
import com.voltcanary.aiagent.port.TraceStatus;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import java.util.Map;
import java.util.UUID;

/** Exactly one exchange; retries, selection, timeout and cost reservation belong to A2. */
public final class PrimaryModelTransport implements RoutedModelCalls.WireAdapter {

    private final ObjectMapper mapper;
    private final io.micrometer.observation.ObservationRegistry observations;
    private final AiResolvedModel model;
    private final AuthenticatedUser user;
    private final AiAgentModelRunRecorder runs;
    private final com.voltcanary.aiagent.service.WidgetCatalogueSearch catalogueSearch;
    private final Map<String, JsonNode> catalogueHints =
        new java.util.concurrent.ConcurrentHashMap<>();
    private final com.voltcanary.aiagent.orchestration.contract.ProtocolValidator validator;
    private final PlannerBindingScope plannerBindings;
    private final Map<String, StrictOutputProjection> projections =
        new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, PrimaryPlannerProjection> plannerProjections =
        new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, DashboardCreationPeriodProjection> creationProjections =
        new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Set<String> dashboardRequests =
        java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final Map<String, DashboardWidgetReferences> widgetReferences =
        new java.util.concurrent.ConcurrentHashMap<>();

    public PrimaryModelTransport(
        ObjectMapper mapper,
        AiResolvedModel model,
        AuthenticatedUser user,
        AiAgentModelRunRecorder runs
    ) {
        this(
            mapper,
            model,
            user,
            runs,
            new com.voltcanary.aiagent.service.WidgetCatalogueSearch(mapper, null)
        );
    }

    @Override
    public JsonNode prepareContext(
        JsonNode request,
        com.voltcanary.aiagent.orchestration.routing.AttemptLedger ledger,
        com.voltcanary.aiagent.orchestration.routing.AttemptLedger.Turn turn,
        com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.RoutingPolicy policy,
        UUID callId,
        ModelCallPhase phase
    ) {
        if (
            phase == ModelCallPhase.VERIFY ||
            !com.voltcanary.aiagent.service.DashboardSkillContract.supports(
                request.path("intentId").asText()
            )
        ) {
            return request;
        }
        for (var loaded : request.path("loadResults")) {
            if (
                !loaded.path("loaderId").asText().equals(ContextLoaderIds.WORKFLOW_CONTEXT) ||
                !(loaded.at("/data/context") instanceof
                    com.fasterxml.jackson.databind.node.ObjectNode context) ||
                !context.path("dashboardWidgetTypes").isArray()
            ) continue;
            var catalogue = context.path("dashboardWidgetTypes");
            String query = request.path("message").asText();
            String key = SkillRegistry.digest(
                turn.turnId() + ":" + catalogueSearch.identity() + ":" + catalogue + ":" + query
            );
            var hints = catalogueHints.computeIfAbsent(key, ignored -> {
                var found = catalogueSearch.search(catalogue, query, (purpose, texts) ->
                    BudgetedEmbedding.exchange(
                        mapper,
                        catalogueSearch.identity(),
                        com.voltcanary.aiagent.service.WidgetCatalogueSearch.VERSION,
                        "widget-catalogue",
                        catalogueSearch::embed,
                        ledger,
                        turn,
                        policy,
                        request.path("stepId").asText(),
                        callId,
                        purpose,
                        texts
                    )
                );
                com.voltcanary.aiagent.trace.AssistantTrace.event(
                    "CONTEXT",
                    TraceStatus.OBSERVED,
                    "WIDGET_CAPABILITY_RETRIEVAL",
                    Map.of(
                        "catalogueDigest",
                        found.path("catalogueDigest").asText(),
                        "retrievalMode",
                        found.path("mode").asText(),
                        "embeddingCalls",
                        found.path("embeddingCalls").asInt(),
                        "diagnostic",
                        found.path("diagnostic").asText()
                    )
                );
                return found;
            });
            var projectedHints = hints.<com.fasterxml.jackson.databind.node.ObjectNode>deepCopy();
            projectedHints.remove("embeddingCalls");
            context.set("widgetCapabilityMatches", projectedHints);
        }
        return request;
    }

    public PrimaryModelTransport(
        ObjectMapper mapper,
        AiResolvedModel model,
        AuthenticatedUser user,
        AiAgentModelRunRecorder runs,
        com.voltcanary.aiagent.service.WidgetCatalogueSearch catalogueSearch
    ) {
        this(
            mapper,
            model,
            user,
            runs,
            catalogueSearch,
            io.micrometer.observation.ObservationRegistry.NOOP
        );
    }

    public PrimaryModelTransport(
        ObjectMapper mapper,
        AiResolvedModel model,
        AuthenticatedUser user,
        AiAgentModelRunRecorder runs,
        com.voltcanary.aiagent.service.WidgetCatalogueSearch catalogueSearch,
        io.micrometer.observation.ObservationRegistry observations
    ) {
        this(
            mapper,
            model,
            user,
            runs,
            catalogueSearch,
            observations,
            PlannerBindingScope.unscoped()
        );
    }

    private PrimaryModelTransport(
        ObjectMapper mapper,
        AiResolvedModel model,
        AuthenticatedUser user,
        AiAgentModelRunRecorder runs,
        com.voltcanary.aiagent.service.WidgetCatalogueSearch catalogueSearch,
        io.micrometer.observation.ObservationRegistry observations,
        PlannerBindingScope plannerBindings
    ) {
        this.plannerBindings = plannerBindings;
        this.mapper = mapper;
        this.observations = observations;
        this.model = model;
        this.user = user;
        this.runs = runs;
        this.catalogueSearch = catalogueSearch;
        this.validator = new com.voltcanary.aiagent.orchestration.contract.ProtocolValidator(
            mapper
        );
    }

    public PrimaryModelTransport withPlannerBindings(PlannerBindingScope scope) {
        return new PrimaryModelTransport(
            mapper,
            model,
            user,
            runs,
            catalogueSearch,
            observations,
            scope
        );
    }

    @Override
    public String serialize(JsonNode request, JsonNode schema, ModelOutputMode outputMode) {
        return serialize(request, schema, outputMode, null);
    }

    @Override
    public String serializeCorrection(
        JsonNode request,
        JsonNode schema,
        ModelOutputMode outputMode,
        com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected rejected
    ) {
        return serialize(request, schema, outputMode, rejected);
    }

    private String serialize(
        JsonNode request,
        JsonNode schema,
        ModelOutputMode outputMode,
        com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected rejected
    ) {
        if (outputMode == null) throw new ModelRouting.Stop("OUTPUT_MODE_UNSUPPORTED");
        if (request.path("kind").asText().equals("consultation.assignment")) {
            if (rejected != null) throw new ModelRouting.Stop(
                "CONSULTATION_AUTOMATIC_CORRECTION_DISABLED"
            );
            return serializeConsultation(request, schema, outputMode);
        }
        var projected = new PrimaryRequestProjection(mapper, request, schema, plannerBindings);
        if (rejected != null) projected.addCorrection(rejected);
        String serialized = exchange(
            projected.instructions(outputMode, rejected != null),
            projected.input(),
            projected.schema(),
            outputMode,
            new PrimaryExchangeBody.Format(
                "assistant_proposal_v1",
                projected.proposalTool(),
                DashboardProposalTools.description(projected.proposalTool()),
                "wrap the selected response in {proposal: ...}. Free JSON fields are JSON-encoded strings on this wire only. " +
                    "Use null only for nullable fields declared in the selected branch. Omit fields from other outcome or operation branches entirely."
            )
        );
        String digest = SkillRegistry.digest(serialized);
        if (projected.dashboard()) dashboardRequests.add(digest);
        if (projected.plannerProjection() != null) plannerProjections.put(
            digest,
            projected.plannerProjection()
        );
        if (projected.creationProjection() != null) creationProjections.put(
            digest,
            projected.creationProjection()
        );
        if (projected.references() != null) widgetReferences.put(digest, projected.references());
        return serialized;
    }

    private String serializeConsultation(
        JsonNode request,
        JsonNode schema,
        ModelOutputMode outputMode
    ) {
        String instructions =
            BoundedSkillRequests.TRUST_POLICY +
            "\nYou are a bounded read-only specialist. Return exactly one WorkerResponse. " +
            "Echo taskId, attemptId, requirementsRevision and readSetDigest exactly from the assignment. " +
            "Use only declared slots and supplied evidence IDs. Propose loaders, children or a question through the response; never execute them. " +
            "Do not infer user confirmation, invent evidence, or ask about a confirmed or derived slot. " +
            "No recursive model calls or external actions are available.\nRegistered specialist:\n" +
            request.path("instructions").asText();
        var input = request.deepCopy();
        ((ObjectNode) input).remove("instructions");
        if (outputMode == ModelOutputMode.JSON_TEXT) instructions +=
            "\nReturn ONLY JSON matching this schema:\n" + schema;
        return exchange(
            instructions,
            input.toString(),
            schema,
            outputMode,
            new PrimaryExchangeBody.Format(
                "assistant_consultation_v1",
                ReviewedProposalTool.NAME,
                "Return one typed read-only specialist response",
                "wrap the selected response in {proposal: ...}. Free JSON fields are JSON-encoded strings. Optional fields use null when absent."
            )
        );
    }

    /** Remembers how to read a strict answer under the digest of the complete body. */
    private String exchange(
        String instructions,
        String input,
        JsonNode schema,
        ModelOutputMode outputMode,
        PrimaryExchangeBody.Format format
    ) {
        var body = PrimaryExchangeBody.of(
            mapper,
            model.modelConfig(),
            instructions,
            input,
            schema,
            outputMode,
            format
        );
        if (body.projection() != null) projections.put(
            SkillRegistry.digest(body.text()),
            body.projection()
        );
        return body.text();
    }

    @Override
    public JsonNode normalize(JsonNode proposal, String completeSerializedBody) {
        var projection = plannerProjections.get(SkillRegistry.digest(completeSerializedBody));
        if (projection != null) return projection.normalize(proposal, validator);
        var creation = creationProjections.get(SkillRegistry.digest(completeSerializedBody));
        if (creation != null) proposal = creation.normalize(proposal);
        var references = widgetReferences.get(SkillRegistry.digest(completeSerializedBody));
        if (references != null) proposal = references.lower(proposal);
        return dashboardRequests.contains(SkillRegistry.digest(completeSerializedBody))
            ? DashboardProposalIdentifiers.normalize(proposal)
            : proposal;
    }

    @Override
    public BudgetedModelCalls.Reply send(
        String body,
        ModelRouting.Route route,
        long timeout
    ) throws Exception {
        return send(body, route, timeout, null);
    }

    @Override
    public BudgetedModelCalls.Reply send(
        String body,
        ModelRouting.Route route,
        long timeout,
        DispatchPermit permit
    ) throws Exception {
        if (permit != null) permit.verifyBody(body);
        long started = System.nanoTime();
        UUID planId = null;
        try {
            ModelOutputMode mode = route.candidate().outputMode().modelCallMode();
            var prepared = new PreparedExchangeFactory(mapper).prepare(body, mode);
            planId = prepared.planId();
            JsonNode schema = prepared.schema() == null ? null : mapper.readTree(prepared.schema());
            var result = new com.voltcanary.aiagent.adapter.springai.SpringAiExchange(
                mapper,
                observations
            ).call(
                model,
                prepared.instructions(),
                prepared.input(),
                schema,
                prepared.nativeTools(),
                prepared.nativeTools()
                    ? prepared.tool()
                    : com.voltcanary.aiagent.adapter.springai.ReviewedProposalTool.NAME,
                timeout,
                permit
            );
            var reply = complete(result, mode, body);
            record(
                reply.completionCode() == null ? ModelRunStatus.SUCCESS : ModelRunStatus.FAILED,
                java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started),
                reply.completionCode(),
                reply.completionCode() == null ? null : "Rejected response; actual usage retained",
                planId
            );
            return reply;
        } catch (Exception failure) {
            Integer status = com.voltcanary.aiagent.adapter.springai.SpringAiFailures.status(
                failure
            );
            String code = status == null ? "SPRING_AI_PROVIDER_FAILED" : "PROVIDER_HTTP_" + status;
            record(
                ModelRunStatus.FAILED,
                java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started),
                code,
                "Provider exchange failed; no automatic retry",
                planId
            );
            if (status != null) throw new ModelRouting.Stop(code);
            throw failure;
        }
    }

    private void record(
        ModelRunStatus status,
        long elapsed,
        String code,
        String message,
        UUID planId
    ) {
        try {
            runs.record(
                user.accountId(),
                user.userId(),
                model,
                status,
                elapsed,
                code,
                message,
                planId
            );
        } catch (RuntimeException diagnosticFailure) {
            // The durable budget ledger still owns the required exchange outcome and available usage.
            com.voltcanary.aiagent.trace.AssistantTrace.event(
                "CAPTURE",
                TraceStatus.UNKNOWN,
                "MODEL_RUN_DETAIL_LOSS",
                Map.of()
            );
        }
    }

    /** Provider-neutral completion; strict lowering never grants domain execution. */
    public BudgetedModelCalls.Reply complete(
        com.voltcanary.aiagent.adapter.springai.SpringAiExchange.Result result,
        ModelOutputMode mode,
        String body
    ) {
        String text = result.text();
        String code = result.failure();
        if (code == null && mode != ModelOutputMode.JSON_TEXT) {
            var projection = projections.get(SkillRegistry.digest(body));
            if (projection == null) code = "STRICT_PROJECTION_MISSING";
            else try {
                text = projection.normalize(validator.parse(text)).toString();
            } catch (ModelRouting.Stop invalid) {
                code = invalid.getMessage();
            } catch (IllegalArgumentException invalid) {
                code = "STRICT_OUTPUT_INVALID";
            }
        }
        return new BudgetedModelCalls.Reply(mode, code == null ? text : "", result.usage(), code);
    }
}
