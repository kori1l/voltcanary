package com.voltcanary.aiagent;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.voltcanary.aiagent.adapter.JdbcCollaborationStore;
import com.voltcanary.aiagent.adapter.JdbcContextCursors;
import com.voltcanary.aiagent.adapter.JdbcContextHistory;
import com.voltcanary.aiagent.adapter.JdbcWorkflowContextStore;
import com.voltcanary.aiagent.adapter.PrimaryOrchestrationJournal;
import com.voltcanary.aiagent.adapter.ScopedReviewContext;
import com.voltcanary.aiagent.config.PrimaryAssistantConfiguration;
import com.voltcanary.aiagent.config.PrimaryRuntimeWiring;
import com.voltcanary.aiagent.conversation.AssistantTraces;
import com.voltcanary.aiagent.domain.AiModelConfig;
import com.voltcanary.aiagent.domain.AiModelProvider;
import com.voltcanary.aiagent.domain.AiModelProviderType;
import com.voltcanary.aiagent.domain.ConversationMessageKind;
import com.voltcanary.aiagent.domain.DashboardOperation;
import com.voltcanary.aiagent.domain.outcome.ComposedDashboard;
import com.voltcanary.aiagent.llm.AiResolvedModel;
import com.voltcanary.aiagent.llm.adapter.AiAgentModelRunRecorder;
import com.voltcanary.aiagent.llm.adapter.AiModelResolver;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.context.ContextLoaderIds;
import com.voltcanary.aiagent.orchestration.context.ContextLoading;
import com.voltcanary.aiagent.orchestration.context.ConversationHistoryLoader;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.ModelRoutingMode;
import com.voltcanary.aiagent.orchestration.contract.PlannerDecision;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.contract.StepOutcome;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.service.DashboardOperationProtocol;
import com.voltcanary.aiagent.service.DashboardPlanningContext;
import com.voltcanary.aiagent.service.DashboardSkillContract;
import com.voltcanary.aiagent.service.PrimaryRuntime;
import com.voltcanary.aiagent.service.PrimarySkillPackages;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import com.voltcanary.common.web.JacksonRestClients;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/** The composed planner runtime over the real stores, with a scripted loopback provider and dashboard owner. */
final class PrimaryRuntimeFixture implements AutoCloseable {

    private static final int EPHEMERAL_PORT = 0;
    private static final int DEFAULT_BACKLOG = 0;
    private static final int MODEL_TIMEOUT_MILLIS = 20_000;
    private static final String DEVICE_REF = "pump";
    private static final UUID DEVICE_ID = UUID.randomUUID();
    final IntentScenarioSupport support = new IntentScenarioSupport();
    private final Queue<Function<JsonNode, JsonNode>> script = new ArrayDeque<>();
    private final HttpServer server;
    private final AiResolvedModel model;
    private final PrimaryRuntime runtime;
    private volatile AssertionError scriptFailure;
    private volatile ObjectNode draft;
    private volatile String lastRequest = "";
    /** Corrupts the owner's result, to prove that the candidate itself is checked. */
    private volatile Consumer<ObjectNode> ownerFault = definition -> {};

    PrimaryRuntimeFixture() throws Exception {
        new ResourceDatabasePopulator(
            new ClassPathResource("db/migration/V010__assistant_primary_bindings.sql"),
            new ClassPathResource("db/migration/V011__assistant_collaboration.sql")
        ).execute(support.jdbc.getDataSource());
        server = HttpServer.create(
            new InetSocketAddress(InetAddress.getLoopbackAddress(), EPHEMERAL_PORT),
            DEFAULT_BACKLOG
        );
        server.createContext("/chat/completions", this::complete);
        server.createContext("/dashboards/composition/prepare", this::compose);
        server.createContext("/dashboards/", exchange -> reply(exchange, draft));
        server.start();
        String url =
            "http://" +
            InetAddress.getLoopbackAddress().getHostAddress() +
            ":" +
            server.getAddress().getPort();
        model = model(url);
        runtime = runtime(url);
    }

    private AiResolvedModel model(String url) {
        var provider = new AiModelProvider();
        provider.setId(UUID.randomUUID());
        provider.setName("Loopback");
        provider.setProviderType(AiModelProviderType.OPENAI);
        provider.setBaseUrl(url);
        var config = new AiModelConfig();
        config.setId(UUID.randomUUID());
        config.setModelId("scripted-fixture");
        config.setTimeoutMs(MODEL_TIMEOUT_MILLIS);
        return new AiResolvedModel(provider, config, "fixture");
    }

    private PrimaryRuntime runtime(String url) {
        var f = support;
        var properties = new AiAgentProperties();
        properties.getServices().setDashboardBaseUrl(url);
        var dashboards = mock(DashboardPlanningContext.class);
        when(dashboards.enrich(any(), any(), any())).thenAnswer(call -> {
            AuthorizedPlanningContext.Prepared base = call.getArgument(0);
            Map<String, Object> input = call.getArgument(1);
            var context = new HashMap<>(base.context());
            context.put("dashboardDataChoices", List.of());
            context.put("selectedDashboardDeviceRefs", List.of(DEVICE_REF));
            if (input.get("previousDashboardIntent") instanceof Map<?, ?> previous) {
                var hint = new HashMap<String, Object>();
                previous.forEach((key, value) -> hint.put(String.valueOf(key), value));
                hint.remove("deviceIds");
                hint.put("deviceRefs", List.of(DEVICE_REF));
                context.put("previousDashboardIntent", hint);
            }
            var device = new AuthorizedPlanningContext.ResourceRef(
                DEVICE_REF,
                PlanningResourceKind.DEVICE,
                DEVICE_ID.toString(),
                Map.of("name", "Pump")
            );
            return new AuthorizedPlanningContext.Prepared(base.scope(), context, List.of(device));
        });
        var domain = PrimaryAssistantConfiguration.primaryDomain(
            f.mapper,
            f.validator,
            f.store,
            f.reviews,
            f.contexts,
            dashboards,
            properties,
            JacksonRestClients.builder(),
            new PrimaryOrchestrationJournal(f.jdbc, f.store, f.mapper),
            f.jdbc,
            f.clock
        );
        var registry = new SkillRegistry(
            f.validator,
            PrimarySkillPackages.build(f.mapper, f.validator, List.of())
        );
        var history = new JdbcContextHistory(f.jdbc, f.clock);
        var resolver = mock(AiModelResolver.class);
        when(resolver.resolve(any(), any(), any())).thenReturn(Optional.of(model));
        return new PrimaryRuntimeWiring(
            f.mapper,
            f.validator,
            f.store,
            f.ledger(),
            history,
            new ScopedReviewContext(f.reviews, f.store, f.contexts, f.validator, f.mapper),
            new ContextLoading(
                f.mapper,
                registry,
                f.validator,
                new JdbcContextCursors(f.jdbc, f.clock),
                List.of(
                    domain,
                    new ConversationHistoryLoader(history, f.mapper, f.validator, f.clock)
                ),
                // Owner pages carry the current time, so freshness needs a running clock.
                Clock.systemUTC()
            ),
            f.receipts,
            mock(AssistantTraces.class),
            resolver,
            mock(AiAgentModelRunRecorder.class),
            f.runner,
            new JdbcCollaborationStore(f.jdbc, f.transactions, f.mapper),
            f.contexts,
            registry,
            domain,
            mock(PrimaryDeviceReads.class),
            new JdbcWorkflowContextStore(f.jdbc, f.mapper, f.validator),
            f.clock
        ).runtime();
    }

    /** Queues the next provider reply; the function receives the exact projected request input. */
    void script(Function<JsonNode, JsonNode> reply) {
        script.add(reply);
    }

    void assertScriptConsumed() {
        if (scriptFailure != null) {
            throw scriptFailure;
        }
        assertTrue(script.isEmpty(), "Unused provider replies: " + script.size());
    }

    IntentPlans.State send(IntentPlans.State state, String message) {
        return send(state, message, null);
    }

    IntentPlans.State send(IntentPlans.State state, String message, UUID selectedReview) {
        var engine = runtime.engine(support.session, model);
        var result = engine
            .turns()
            .submit(
                support.session,
                support.conversation,
                state == null ? null : state.planId(),
                new AssistantProtocol.TurnSubmit(
                    AssistantProtocol.VERSION,
                    "turn.submit",
                    UUID.randomUUID().toString(),
                    state == null ? 0L : state.revision(),
                    message,
                    selectedReview == null ? null : selectedReview.toString(),
                    List.of(),
                    new AssistantProtocol.RoutingPreference(
                        ModelRoutingMode.PINNED,
                        engine.policyId(),
                        model.modelConfig().getId().toString()
                    ),
                    state == null || state.pendingQuestion() == null
                        ? null
                        : state.pendingQuestion().questionId()
                ),
                engine.policyId(),
                engine.policyVersion(),
                engine.skills()
            );
        if (scriptFailure != null) {
            throw scriptFailure;
        }
        return result;
    }

    IntentPlans.State confirm(IntentPlans.State state, String step) {
        var result = support.confirm(state, step);
        var action = support.reviews
            .find(state.reviews().get(step).reviewId(), support.session.owner())
            .plan()
            .actions()
            .getFirst();
        if (
            action.tool() == AgentTool.CREATE_DASHBOARD ||
            action.tool() == AgentTool.UPDATE_DASHBOARD_DRAFT
        ) {
            var receipt = receipt(state.reviews().get(step)).actions().get(action.id());
            if (receipt.result().hasNonNull("dashboardId")) {
                saveDraft(
                    receipt.result().path("dashboardId").asText(),
                    support.mapper.valueToTree(action.parameters().get("definition"))
                );
            }
        }
        return result;
    }

    void saveDraft(String dashboardId, JsonNode definition) {
        var next = support.mapper
            .createObjectNode()
            .put("dashboardId", dashboardId)
            .put("etag", UUID.randomUUID().toString())
            .put("baseRevision", 1);
        next.set("definition", definition);
        draft = next;
    }

    void ownerFault(Consumer<ObjectNode> fault) {
        ownerFault = fault;
    }

    ObjectNode draft() {
        return draft.deepCopy();
    }

    /** The plan started after the given one; the fixture clock is fixed, so time cannot order them. */
    IntentPlans.State planAfter(IntentPlans.State earlier) {
        var id = support.jdbc.queryForObject(
            "select id from ai_orchestrations where conversation_id=? and id<>?",
            UUID.class,
            support.conversation,
            earlier.planId()
        );
        return support.store.read(support.session.owner(), id);
    }

    /** The provider body of the latest call, including any correction feedback. */
    String lastRequest() {
        return lastRequest;
    }

    String dashboardId() {
        return draft.path("dashboardId").asText();
    }

    IntentPlans.Receipt receipt(IntentPlans.Review review) {
        return support.receipts.inspect(review, support.session);
    }

    String describe(IntentPlans.State state) {
        return support.mapper.valueToTree(state) + " traces " + support.traceEvents;
    }

    ObjectNode plan(PlannerDecision decision, String step, String intent, String... goals) {
        var response = support.mapper
            .createObjectNode()
            .put("version", AssistantProtocol.VERSION)
            .put("kind", "planner.response")
            .put("decision", decision.name())
            .put("explanation", "Route the request");
        response.putNull("targetStepId").putNull("question");
        response.putArray("supersedesStepIds");
        response.putArray("supersedesGoalIds");
        var proposedGoals = response.putArray("proposedGoals");
        for (String goal : goals) {
            proposedGoals.addObject().put("goalId", goal).put("text", "Requested change");
        }
        var proposed = response
            .putArray("steps")
            .addObject()
            .put("stepId", step)
            .put("intentId", intent);
        proposed.putArray("dependsOn");
        proposed.putArray("inputs");
        var served = proposed.putArray("goalIds");
        for (String goal : goals) {
            served.add(goal);
        }
        return response;
    }

    /** Replaces an unexecuted step, which keeps the retained goals and adds one. */
    ObjectNode amend(String step, String intent, String replaced, String goal, String... retained) {
        var response = plan(PlannerDecision.AMEND, step, intent, goal);
        response.withArray("supersedesStepIds").add(replaced);
        for (String old : retained) {
            response.withArray("/steps/0/goalIds").add(old);
        }
        return response;
    }

    ObjectNode needContext() {
        var response = step(StepOutcome.NEED_CONTEXT);
        response
            .putArray("requests")
            .addObject()
            .put("loaderId", ContextLoaderIds.WORKFLOW_CONTEXT)
            .put("argumentsSchemaId", ContextLoaderIds.WORKFLOW_ARGUMENTS_SCHEMA)
            .putNull("cursor")
            .putObject("arguments")
            .putArray("deviceIds");
        return response;
    }

    ObjectNode create(String name) {
        var response = rename(DashboardSkillContract.CREATE, name);
        var payload = response
            .withObject("/command/payload")
            .put("dashboardPeriod", "LAST_24_HOURS");
        payload
            .withArray("operations")
            .addObject()
            .put("op", "add_note")
            .put("id", "note")
            .put("title", "Shift notes")
            .put("text", "Check the pump");
        return response;
    }

    ObjectNode createEmpty(String name) {
        var response = rename(DashboardSkillContract.CREATE, name);
        response
            .withObject("/command/payload")
            .put("dashboardPeriod", "LAST_24_HOURS")
            .withArray("operations")
            .addObject()
            .put("op", DashboardOperation.LEAVE_EMPTY)
            .put("id", "empty");
        return response;
    }

    /** Stores an earlier message of this conversation without running a turn. */
    void message(ConversationMessageKind kind, String text) {
        support.jdbc.update(
            "update ai_conversations set revision=revision+1 where id=?",
            support.conversation
        );
        support.jdbc.update(
            """
            insert into ai_conversation_messages(id,conversation_id,sequence,request_id,role,kind,display_text,redacted,created_at)
            select ?,id,revision,?,?,?,?,false,updated_at from ai_conversations where id=?
            """,
            UUID.randomUUID(),
            UUID.randomUUID(),
            kind.role().wireValue(),
            kind.name(),
            text,
            support.conversation
        );
    }

    ObjectNode rename(String intent, String name) {
        return operations(
            intent,
            support.mapper
                .createObjectNode()
                .put("op", "rename_dashboard")
                .put("id", "name")
                .put("name", name)
        );
    }

    ObjectNode operations(String intent, ObjectNode... operations) {
        var response = step(StepOutcome.PREPARED);
        var items = response
            .putObject("command")
            .put("schemaId", intent + ":command:" + DashboardSkillContract.VERSION)
            .put("schemaVersion", DashboardSkillContract.VERSION)
            .putObject("payload")
            .put("protocol", DashboardOperationProtocol.VERSION)
            .putArray("operations");
        for (var operation : operations) {
            items.add(operation);
        }
        return response;
    }

    /** The latest answer that the user sees in the conversation. */
    String lastReply() {
        return support.jdbc
            .queryForList(
                "select display_text from ai_conversation_messages where conversation_id=? and role='assistant' order by sequence desc",
                String.class,
                support.conversation
            )
            .getFirst();
    }

    int savedReviews() {
        return support.jdbc.queryForObject("select count(*) from ai_reviewed_plans", Integer.class);
    }

    ObjectNode step(StepOutcome outcome) {
        return support.mapper
            .createObjectNode()
            .put("version", AssistantProtocol.VERSION)
            .put("kind", "step.response")
            .put("outcome", outcome.name())
            .put("explanation", "Prepare the requested change");
    }

    private void complete(HttpExchange exchange) throws IOException {
        var body = support.mapper.readTree(exchange.getRequestBody());
        lastRequest = body.toString();
        String input = "";
        for (var message : body.path("messages")) {
            if (message.path("role").asText().equals("user")) {
                input = message.path("content").isTextual()
                    ? message.path("content").asText()
                    : message.at("/content/0/text").asText();
            }
        }
        JsonNode proposal;
        try {
            var next = script.poll();
            if (next == null) {
                throw new AssertionError("Unexpected provider call: " + input);
            }
            proposal = next.apply(support.mapper.readTree(input));
        } catch (AssertionError failure) {
            if (scriptFailure == null) {
                scriptFailure = failure;
            }
            exchange.sendResponseHeaders(HttpStatus.BAD_REQUEST.value(), -1);
            exchange.close();
            return;
        }
        var reply = support.mapper
            .createObjectNode()
            .put("id", "fixture")
            .put("object", "chat.completion")
            .put("created", 1)
            .put("model", "scripted-fixture");
        reply
            .putArray("choices")
            .addObject()
            .put("index", 0)
            .put("finish_reason", "stop")
            .putObject("message")
            .put("role", "assistant")
            .put("content", proposal.toString());
        reply(exchange, reply);
    }

    /** The owner's preparation response over the shared composition stand-in. */
    private void compose(HttpExchange exchange) throws IOException {
        var request = support.mapper.readTree(exchange.getRequestBody());
        var response = support.mapper
            .createObjectNode()
            .put("status", "READY")
            .put("digest", SkillRegistry.digest(request.toString()));
        var devices = new ArrayList<String>();
        for (var id : request.path("deviceIds")) {
            devices.add(id.asText());
            var device = response
                .withArray("devices")
                .addObject()
                .put("id", id.asText())
                .put("name", "Pump");
            device
                .putArray("sources")
                .addObject()
                .put(
                    "id",
                    UUID.nameUUIDFromBytes(id.asText().getBytes(StandardCharsets.UTF_8)).toString()
                )
                .put("sourceId", "feed-" + id.asText());
        }
        var panels = support.mapper.convertValue(
            request.path("widgets"),
            new TypeReference<List<Map<String, Object>>>() {}
        );
        var definition = ComposedDashboard.definition(
            request.path("name").asText().trim(),
            request.path("period").asText(),
            devices,
            panels
        );
        ownerFault.accept(definition);
        response.set("definition", definition);
        reply(exchange, response);
    }

    private void reply(HttpExchange exchange, JsonNode value) throws IOException {
        if (value == null) {
            exchange.sendResponseHeaders(HttpStatus.NOT_FOUND.value(), -1);
            exchange.close();
            return;
        }
        byte[] bytes = support.mapper.writeValueAsBytes(value);
        exchange.getResponseHeaders().set("Content-Type", MediaType.APPLICATION_JSON_VALUE);
        exchange.sendResponseHeaders(HttpStatus.OK.value(), bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
