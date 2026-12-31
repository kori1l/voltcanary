package com.voltcanary.aiagent;

import static com.voltcanary.common.test.SqlStatementCounter.statementsOf;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.adapter.JdbcAssistantTraces;
import com.voltcanary.aiagent.adapter.JdbcIntentPlanStore;
import com.voltcanary.aiagent.adapter.JdbcPlanStore;
import com.voltcanary.aiagent.conversation.ConversationCompletion;
import com.voltcanary.aiagent.conversation.ConversationContracts;
import com.voltcanary.aiagent.conversation.ConversationStore;
import com.voltcanary.aiagent.domain.ConversationMessageKind;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.FactConfirmation;
import com.voltcanary.aiagent.orchestration.contract.FocusOrigin;
import com.voltcanary.aiagent.orchestration.contract.ParameterOrigin;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationRequestKind;
import com.voltcanary.aiagent.port.AssistantTraceRecorder;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.port.TraceStatus;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Prepared;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.ResourceRef;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Scope;
import com.voltcanary.aiagent.settings.AiTaskProperties;
import com.voltcanary.aiagent.settings.ConversationProperties;
import com.voltcanary.aiagent.settings.TraceProperties;
import com.voltcanary.common.test.SqlStatementCounter;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;

/** The number of statements must not depend on the number of plans, facts or references. */
class StoreStatementCountTest {

    private static final int MANY = 8;
    private static final Duration PAST_RECOVERY_DELAY = Duration.ofMinutes(11);

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final Scope owner = new Scope(UUID.randomUUID(), UUID.randomUUID());
    private JdbcTemplate jdbc;
    private TransactionTemplate transactions;
    private ConversationStore conversations;
    private PlanStore plans;

    @BeforeEach
    void database() {
        var source = new DriverManagerDataSource(
            "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
            "sa",
            ""
        );
        new JdbcTemplate(source).execute(
            "create domain if not exists timestamptz as timestamp with time zone"
        );
        new ResourceDatabasePopulator(
            new ClassPathResource("db/migration/V002__durable_reviewed_plans.sql"),
            new ClassPathResource("db/migration/V004__assistant_conversations.sql"),
            new ClassPathResource("db/migration/V005__assistant_message_provenance.sql"),
            new ClassPathResource("db/migration/V006__assistant_trace_events.sql"),
            new ClassPathResource("db/migration/V007__assistant_model_attempt_budgets.sql"),
            new ClassPathResource("db/migration/V008__assistant_intent_plans.sql"),
            new ClassPathResource("db/migration/V009__assistant_context_cursors.sql")
        ).execute(source);
        var counted = SqlStatementCounter.counting(source);
        jdbc = new JdbcTemplate(counted);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(counted));
        conversations = new ConversationStore(
            jdbc,
            transactions,
            new ConversationProperties(),
            mapper,
            Clock.systemUTC()
        );
        plans = new JdbcPlanStore(jdbc, mapper, new AiTaskProperties(), Clock.systemUTC());
    }

    @Test
    void savingAPlanWritesReferencesAndActionsInBatches() throws Exception {
        assertThat(statementsOf(() -> save(MANY, MANY))).hasSameSizeAs(
            statementsOf(() -> save(1, 1))
        );
    }

    @Test
    void savedReferencesAndActionsKeepTheirOrder() {
        var plan = plan(MANY);
        var saved = plans.save(plan, new Prepared(owner, Map.of(), references(MANY)));

        assertThat(saved.refs()).containsExactlyElementsOf(references(MANY));
        assertThat(plans.actionResults(plan))
            .extracting(result -> result.actionId())
            .containsExactlyElementsOf(plan.actions().stream().map(AgentAction::id).toList());
    }

    @Test
    void recordedReceiptsCostNothingPerReceipt() throws Exception {
        UUID one = conversationWithReceipts(1);
        UUID many = conversationWithReceipts(MANY);
        conversations.reconcile(owner, one);
        conversations.reconcile(owner, many);

        assertThat(statementsOf(() -> conversations.reconcile(owner, many))).hasSameSizeAs(
            statementsOf(() -> conversations.reconcile(owner, one))
        );
        assertThat(
            conversations
                .messages(owner, many, 0, 100)
                .items()
                .stream()
                .filter(message -> message.kind() == ConversationMessageKind.EXECUTION)
        ).hasSize(MANY);
    }

    @Test
    void interruptedStagesReadNoReceiptOneByOne() throws Exception {
        var traces = new JdbcAssistantTraces(
            jdbc,
            transactions,
            conversations,
            new TraceProperties(),
            mapper,
            Clock.systemUTC()
        );
        var one = interruptedStages(traces, 1);
        var many = interruptedStages(traces, MANY);

        assertThat(receiptReads(traces, one)).isEqualTo(receiptReads(traces, many)).isEqualTo(1);
        assertThat(
            traces
                .read(owner, many.conversationId(), many.turnId(), 0, 100)
                .items()
                .stream()
                .filter(event -> event.status() == TraceStatus.FAILED)
        )
            .hasSize(MANY)
            .allSatisfy(event ->
                assertThat(event.details()).containsEntry("executionStatus", "FAILED")
            );
    }

    @Test
    void confirmedFactsAreRecordedInBatchesWithConsecutiveSequences() throws Exception {
        var store = new JdbcIntentPlanStore(
            jdbc,
            transactions,
            mapper,
            new ProtocolValidator(mapper),
            Clock.systemUTC(),
            Duration.ofMinutes(5)
        );
        var one = confirmation(store, 1);
        var many = confirmation(store, MANY);

        var statementsForOne = statementsOf(() ->
            store.commit(one.token(), one.state(), "Done", true)
        );
        assertThat(
            statementsOf(() -> store.commit(many.token(), many.state(), "Done", true))
        ).hasSameSizeAs(statementsForOne);
        assertThat(
            jdbc.queryForList(
                "select fact_id from ai_orchestration_resource_events where conversation_id=? order by sequence",
                String.class,
                many.state().conversationId()
            )
        ).containsExactlyElementsOf(
            many
                .state()
                .facts()
                .stream()
                .map(fact -> fact.fact().factId())
                .toList()
        );
    }

    private long receiptReads(
        JdbcAssistantTraces traces,
        AssistantTraceRecorder.Correlation turn
    ) throws Exception {
        return statementsOf(() -> traces.read(owner, turn.conversationId(), turn.turnId(), 0, 100))
            .stream()
            .filter(sql -> sql.contains("ai_reviewed_plans") || sql.contains("ai_plan_actions"))
            .count();
    }

    private AssistantTraceRecorder.Correlation interruptedStages(
        JdbcAssistantTraces traces,
        int count
    ) {
        UUID conversation = conversations.create(owner, UUID.randomUUID()).id();
        var request = request(0);
        conversations.begin(owner, conversation, request, "hash");
        var turn = traces.input(owner, conversation, request.requestId());
        for (int index = 0; index < count; index++) {
            var plan = save(0, 1);
            jdbc.update("update ai_plan_actions set status='FAILED' where plan_id=?", plan.id());
            traces.append(
                turn,
                UUID.randomUUID(),
                "EXECUTION",
                TraceStatus.STARTED,
                null,
                null,
                Map.of("reviewId", plan.id(), "actionId", plan.actions().getFirst().id())
            );
        }
        jdbc.update(
            "update ai_assistant_trace_events set created_at=? where conversation_id=?",
            Timestamp.from(Instant.now().minus(PAST_RECOVERY_DELAY)),
            conversation
        );
        return turn;
    }

    private UUID conversationWithReceipts(int count) {
        UUID conversation = conversations.create(owner, UUID.randomUUID()).id();
        for (int index = 0; index < count; index++) {
            var plan = save(0, 1);
            var request = request(conversations.get(owner, conversation).revision());
            conversations.begin(owner, conversation, request, "hash" + index);
            conversations.finish(
                owner,
                conversation,
                request.requestId(),
                plan.id(),
                null,
                "Review",
                ConversationCompletion.COMPLETED
            );
            jdbc.update("update ai_reviewed_plans set status='FAILED' where id=?", plan.id());
        }
        return conversation;
    }

    private record Confirmation(IntentPlans.Token token, IntentPlans.State state) {}

    private Confirmation confirmation(JdbcIntentPlanStore store, int count) {
        UUID conversation = conversations.create(owner, UUID.randomUUID()).id();
        var seed = state(conversation, UUID.randomUUID(), List.of(), List.of());
        var token = store
            .begin(
                owner,
                seed,
                UUID.randomUUID(),
                0,
                OrchestrationRequestKind.TURN,
                "{}",
                "Create devices",
                false
            )
            .token();
        var steps = new ArrayList<AssistantProtocol.StepState>();
        var facts = new ArrayList<IntentPlans.Confirmed>();
        for (int index = 0; index < count; index++) {
            var plan = save(0, 1);
            steps.add(step(index, plan));
            facts.add(fact(index, plan, token.messageId()));
        }
        return new Confirmation(token, state(conversation, seed.planId(), steps, facts));
    }

    private AssistantProtocol.StepState step(int index, AgentPlan plan) {
        return new AssistantProtocol.StepState(
            "step-" + index,
            "CREATE_DEVICE",
            "1",
            "1",
            0L,
            List.of(),
            List.of(),
            List.of("goal"),
            StepStatus.SUCCEEDED,
            plan.id().toString(),
            plan.id().toString(),
            null
        );
    }

    private IntentPlans.Confirmed fact(int index, AgentPlan plan, UUID message) {
        return new IntentPlans.Confirmed(
            new AssistantProtocol.Fact(
                "fact-" + index,
                "deviceId",
                mapper.getNodeFactory().textNode(UUID.randomUUID().toString()),
                ParameterOrigin.DOMAIN_RECEIPT,
                message.toString(),
                plan.id().toString(),
                FactConfirmation.CONFIRMED
            ),
            "device-id",
            new IntentPlans.Output(
                "deviceId",
                "device-id",
                plan.id(),
                plan.actions().getFirst().id(),
                "/deviceId",
                PlanningResourceKind.DEVICE
            )
        );
    }

    private IntentPlans.State state(
        UUID conversation,
        UUID plan,
        List<AssistantProtocol.StepState> steps,
        List<IntentPlans.Confirmed> facts
    ) {
        return new IntentPlans.State(
            plan,
            conversation,
            0,
            PlanStatus.ACTIVE,
            steps,
            List.of(),
            facts,
            null,
            new AssistantProtocol.Focus(null, null, null, null, FocusOrigin.NONE),
            Map.of(),
            Map.of(),
            Map.of(),
            "policy",
            "1",
            Instant.now().plus(Duration.ofMinutes(30)),
            List.of()
        );
    }

    private ConversationContracts.Submit request(long revision) {
        return new ConversationContracts.Submit(
            UUID.randomUUID(),
            revision,
            "Create devices",
            Map.of(),
            null,
            null,
            null,
            null,
            false,
            null
        );
    }

    private AgentPlan save(int references, int actions) {
        var plan = plan(actions);
        plans.save(plan, new Prepared(owner, Map.of(), references(references)));
        return plan;
    }

    private AgentPlan plan(int actions) {
        var values = new ArrayList<AgentAction>();
        for (int index = 0; index < actions; index++) {
            values.add(
                new AgentAction(
                    UUID.randomUUID(),
                    AgentTool.CREATE_DEVICE,
                    "Device",
                    "Device",
                    true,
                    Map.of("name", "Device " + index)
                )
            );
        }
        return new AgentPlan(
            UUID.randomUUID(),
            owner.userId(),
            "Create devices",
            "Review",
            "Review",
            List.of(),
            values,
            Instant.now()
        );
    }

    private List<ResourceRef> references(int count) {
        var values = new ArrayList<ResourceRef>();
        for (int index = 0; index < count; index++) {
            values.add(
                new ResourceRef(
                    "device-" + index,
                    PlanningResourceKind.DEVICE,
                    "resource-" + index,
                    Map.of("name", "Device " + index)
                )
            );
        }
        return values;
    }
}
