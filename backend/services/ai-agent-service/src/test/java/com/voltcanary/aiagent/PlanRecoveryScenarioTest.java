package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.adapter.ExistingOrchestrationReceipts;
import com.voltcanary.aiagent.adapter.JdbcPlanStore;
import com.voltcanary.aiagent.adapter.PrimaryOrchestrationJournal;
import com.voltcanary.aiagent.controller.IntentPlanRecoveryController;
import com.voltcanary.aiagent.conversation.ConversationContracts;
import com.voltcanary.aiagent.conversation.ConversationRequestStatus;
import com.voltcanary.aiagent.conversation.ConversationStore;
import com.voltcanary.aiagent.domain.AiModelConfig;
import com.voltcanary.aiagent.dto.PlanResponse;
import com.voltcanary.aiagent.dto.PlanResponseExecutionStatus;
import com.voltcanary.aiagent.llm.AiResolvedModel;
import com.voltcanary.aiagent.llm.adapter.AiModelResolver;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.ControlAction;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanActions;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.repository.AiModelConfigRepository;
import com.voltcanary.aiagent.security.JwtIdentityService;
import com.voltcanary.aiagent.service.AiAgentOrchestrator;
import com.voltcanary.aiagent.service.PrimaryAssistant;
import com.voltcanary.aiagent.service.PrimaryRuntime;
import com.voltcanary.aiagent.settings.AiTaskProperties;
import com.voltcanary.aiagent.settings.ConversationProperties;
import com.voltcanary.aiagent.settings.PrimaryAssistantProperties;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/** Compares what the console receives after a reload with the stored plan row and receipts. */
class PlanRecoveryScenarioTest {

    private static final String STEP = "device";
    private static final String POLICY_VERSION = "1";
    private static final Duration PAST_EXECUTION_LEASE = Duration.ofHours(1);
    private static final int MESSAGE_PAGE = 100;

    @Test
    void interruptedDispatchIsRecoverableFromItsReceipt() throws Exception {
        verifyInterruptedDispatch(new IntentScenarioSupport());
    }

    @Test
    void lostCompletionIsReadFromTheCompletedReceipt() throws Exception {
        verifyLostCompletion(new IntentScenarioSupport());
    }

    @Test
    void completedReceiptSurvivesReloadWithoutWrites() throws Exception {
        verifyCompletedReload(new IntentScenarioSupport());
    }

    @Test
    void expiredQuestionGivesWayToANewPlan() throws Exception {
        verifyExpiredQuestion(new IntentScenarioSupport());
    }

    @Test
    void expiredPlanOffersNoExecutableReview() throws Exception {
        verifyExpiredReview(new IntentScenarioSupport());
    }

    /** The process stops after the owner claimed the review and before any result was stored. */
    static void verifyInterruptedDispatch(IntentScenarioSupport f) throws Exception {
        var console = new Console(f, reviewModel(f));
        var prepared = f.send(f.orchestration(reviewModel(f)), null, "Create a pump");
        console.confirmAndStop(prepared, false);

        var running = console.reload();
        assertThat(running.pendingStatus()).isEqualTo(ConversationRequestStatus.PENDING);
        console.assertMatchesStorage(running, prepared.planId());

        console.passLeases();
        var interrupted = console.reload();
        assertThat(interrupted.pendingStatus()).isEqualTo(ConversationRequestStatus.UNKNOWN);
        assertThat(interrupted.plan()).isNull();
        assertThat(interrupted.orchestration().at("/steps/0/status").asText()).isEqualTo(
            StepStatus.EXECUTING.name()
        );
        console.assertMatchesStorage(interrupted, prepared.planId());

        // The console offers this control for an interrupted step; it inspects and never dispatches.
        console.retry(interrupted);
        var recovered = console.reload();
        assertThat(recovered.orchestration().at("/steps/0/status").asText()).isEqualTo(
            StepStatus.SUCCEEDED.name()
        );
        assertThat(recovered.plan().executionStatus()).isEqualTo(
            PlanResponseExecutionStatus.SUCCESS
        );
        assertThat(f.mutations).doesNotContainKey(AgentTool.CREATE_DEVICE);
        console.assertMatchesStorage(recovered, prepared.planId());
    }

    /** The owner stored a successful receipt, but the plan never recorded it. */
    static void verifyLostCompletion(IntentScenarioSupport f) throws Exception {
        var console = new Console(f, reviewModel(f));
        var prepared = f.send(f.orchestration(reviewModel(f)), null, "Create a pump");
        console.confirmAndStop(prepared, true);
        console.passLeases();

        var interrupted = console.reload();
        assertThat(interrupted.orchestration().at("/steps/0/status").asText()).isEqualTo(
            StepStatus.EXECUTING.name()
        );
        console.retry(interrupted);
        var recovered = console.reload();
        assertThat(recovered.orchestration().path("status").asText()).isEqualTo(
            PlanStatus.SUCCEEDED.name()
        );
        assertThat(f.mutations.get(AgentTool.CREATE_DEVICE)).hasValue(1);
        assertThat(f.store.read(f.session.owner(), prepared.planId()).facts()).hasSize(1);
        console.assertMatchesStorage(recovered, prepared.planId());
    }

    static void verifyCompletedReload(IntentScenarioSupport f) throws Exception {
        var console = new Console(f, reviewModel(f));
        var prepared = f.send(f.orchestration(reviewModel(f)), null, "Create a pump");
        var completed = f.confirm(prepared, STEP);
        f.restart();

        var first = console.reload();
        var second = console.reload();
        assertThat(second).isEqualTo(first);
        assertThat(first.pendingStatus()).isEqualTo(ConversationRequestStatus.COMPLETED);
        assertThat(first.plan().execution().status()).isEqualTo(ReviewedPlanStatus.SUCCESS);
        assertThat(first.orchestration().path("revision").asLong()).isEqualTo(completed.revision());
        console.assertMatchesStorage(first, prepared.planId());

        // A finished plan keeps its result after its lifetime ends.
        console.expire(prepared.planId());
        var later = console.reload();
        assertThat(later.orchestration().path("status").asText()).isEqualTo(
            PlanStatus.SUCCEEDED.name()
        );
        assertThat(later.plan().execution()).isEqualTo(first.plan().execution());
        assertThat(f.mutations.get(AgentTool.CREATE_DEVICE)).hasValue(1);
        console.assertMatchesStorage(later, prepared.planId());
    }

    /** A conversation outlives its plans, so an unanswered question must not block the next message. */
    static void verifyExpiredQuestion(IntentScenarioSupport f) throws Exception {
        var calls = new AtomicInteger();
        var models = LangGraphAgentIntegrationTest.questionModel(f, calls);
        var console = new Console(f, models);
        var waiting = f.send(f.orchestration(models), null, "Create a device");
        assertThat(waiting.status()).isEqualTo(PlanStatus.WAITING_INPUT);
        console.expire(waiting.planId());
        var stored = console.storedState(waiting.planId());

        var expired = console.reload();
        assertThat(expired.orchestration().path("status").asText()).isEqualTo(
            PlanStatus.EXPIRED.name()
        );
        assertThat(expired.orchestration().path("pendingQuestion").isNull()).isTrue();
        assertThat(expired.plan().executionStatus()).isEqualTo(PlanResponseExecutionStatus.EXPIRED);
        assertThat(expired.plan().clarification()).isNull();
        console.assertMatchesRecovery(expired, waiting.planId());
        assertThat(console.storedState(waiting.planId())).isEqualTo(stored);
        assertThat(calls).hasValue(1);

        var next = console.send("Create a device called Pump", waiting.planId());
        assertThat(next.orchestration().path("planId").asText()).isNotEqualTo(
            waiting.planId().toString()
        );
        assertThat(next.orchestration().path("status").asText()).isEqualTo(
            PlanStatus.WAITING_INPUT.name()
        );
        assertThat(calls).hasValue(2);
        assertThat(console.storedState(waiting.planId())).isEqualTo(stored);
    }

    /** The review's own retry window may be longer than the lifetime of its plan. */
    static void verifyExpiredReview(IntentScenarioSupport f) throws Exception {
        var console = new Console(f, reviewModel(f));
        var prepared = f.send(f.orchestration(reviewModel(f)), null, "Create a pump");
        assertThat(console.reload().plan().executionStatus()).isEqualTo(
            PlanResponseExecutionStatus.READY
        );
        console.expire(prepared.planId());

        var expired = console.reload();
        assertThat(expired.plan().planId()).isEqualTo(prepared.reviews().get(STEP).reviewId());
        assertThat(expired.plan().executionStatus()).isEqualTo(PlanResponseExecutionStatus.EXPIRED);
        console.assertMatchesRecovery(expired, prepared.planId());
        assertThatThrownBy(() -> f.confirm(prepared, STEP)).hasMessageContaining("PLAN_EXPIRED");
        assertThat(f.mutations).isEmpty();

        var next = console.send("Create a pump", prepared.reviews().get(STEP).reviewId());
        assertThat(next.plan().executionStatus()).isEqualTo(PlanResponseExecutionStatus.READY);
        assertThat(next.plan().planId()).isNotEqualTo(expired.plan().planId());
        assertThat(f.mutations).isEmpty();
    }

    private static OrchestrationPorts.Models reviewModel(IntentScenarioSupport f) {
        return new OrchestrationPorts.Models() {
            public AssistantProtocol.PlannerResponse plan(
                IntentPlans.ModelInput input,
                OrchestrationPorts.Session session,
                UUID call
            ) {
                return f.plan(
                    input,
                    List.of(
                        new AssistantProtocol.StepProposal(
                            STEP,
                            "CREATE_DEVICE",
                            List.of(),
                            List.of(),
                            List.of("device-goal")
                        )
                    )
                );
            }

            public AssistantProtocol.StepResponse step(
                IntentPlans.ModelInput input,
                OrchestrationPorts.Session session,
                UUID call
            ) {
                return f.prepared("CREATE_DEVICE", f.mapper.createObjectNode().put("name", "Pump"));
            }
        };
    }

    private static final class ProcessStopped extends Error {}

    /** The production read and submit path over the scenario database. */
    static final class Console {

        private final IntentScenarioSupport f;
        final ConversationStore conversations;
        private final PrimaryAssistant assistant;
        private final IntentPlanRecoveryController recovery;

        Console(IntentScenarioSupport f, OrchestrationPorts.Models models) {
            this.f = f;
            new ResourceDatabasePopulator(
                new ClassPathResource("db/migration/V010__assistant_primary_bindings.sql")
            ).execute(f.jdbc.getDataSource());
            conversations = new ConversationStore(
                f.jdbc,
                f.transactions,
                new ConversationProperties(),
                f.mapper,
                Clock.systemUTC()
            );
            var config = new AiModelConfig();
            config.setId(UUID.randomUUID());
            var selected = new AiResolvedModel(null, config, "unused");
            var resolver = mock(AiModelResolver.class);
            when(resolver.resolve(any(), any(), any())).thenReturn(Optional.of(selected));
            var configs = mock(AiModelConfigRepository.class);
            when(configs.findById(any())).thenReturn(Optional.empty());
            var runtime = mock(PrimaryRuntime.class);
            when(runtime.engine(any(), any())).thenAnswer(call ->
                new PrimaryRuntime.Engine(
                    f.orchestration(models),
                    f.actions(),
                    f.skills,
                    "policy",
                    POLICY_VERSION
                )
            );
            when(runtime.actions()).thenAnswer(call -> f.actions());
            var reviews = mock(AiAgentOrchestrator.class);
            when(reviews.getPlan(any(), any(), any())).thenAnswer(call ->
                review(call.getArgument(1))
            );
            var properties = new PrimaryAssistantProperties();
            properties.setEnabled(true);
            assistant = new PrimaryAssistant(
                runtime,
                new PrimaryOrchestrationJournal(f.jdbc, f.store, f.mapper),
                f.store,
                conversations,
                reviews,
                resolver,
                configs,
                f.contexts,
                f.mapper,
                properties,
                null,
                Clock.systemUTC()
            );
            var identity = mock(JwtIdentityService.class);
            when(identity.parseBearerToken(f.session.authorization())).thenReturn(f.session.user());
            recovery = new IntentPlanRecoveryController(
                f.store,
                identity,
                f.contexts,
                Clock.systemUTC()
            );
        }

        private PlanResponse review(UUID id) {
            var saved = f.reviews.find(id, f.session.owner());
            ObjectNode value = f.mapper.createObjectNode();
            value.put("planId", id.toString()).put("planningStatus", "READY");
            var action = saved.plan().actions().getFirst();
            value.put("confirmationRequired", action.requiresConfirmation());
            value
                .putArray("actions")
                .addObject()
                .put("id", action.id().toString())
                .put("tool", action.tool().name())
                .put("requiresConfirmation", action.requiresConfirmation());
            value.put("version", saved.version()).put("payloadDigest", saved.digest());
            value.put("executionStatus", saved.status().name());
            value.set("execution", f.mapper.valueToTree(saved.execution()));
            return f.mapper.convertValue(value, PlanResponse.class);
        }

        ConversationContracts.Detail reload() {
            conversations.reconcile(f.session.owner(), f.conversation);
            return assistant.detail(f.session.user(), f.conversation, f.session.authorization());
        }

        ConversationContracts.Detail send(String text, UUID parent) {
            return assistant.submit(
                f.session.user(),
                f.conversation,
                new ConversationContracts.Submit(
                    UUID.randomUUID(),
                    conversations.get(f.session.owner(), f.conversation).revision(),
                    text,
                    Map.of(),
                    parent,
                    null,
                    null,
                    null,
                    false,
                    null
                ),
                f.session.authorization()
            );
        }

        void retry(ConversationContracts.Detail displayed) {
            assistant.control(
                f.session.user(),
                UUID.fromString(displayed.orchestration().path("planId").asText()),
                new AssistantProtocol.ControlRequest(
                    AssistantProtocol.VERSION,
                    "control.request",
                    UUID.randomUUID().toString(),
                    displayed.orchestration().path("revision").asLong(),
                    ControlAction.RETRY,
                    STEP
                ),
                f.session.authorization()
            );
        }

        void confirmAndStop(IntentPlans.State state, boolean receiptStored) {
            // The fixture clock is fixed, so an earlier request needs an earlier deadline.
            f.jdbc.update(
                "update ai_conversation_requests set lease_until=?",
                Timestamp.from(f.now.minus(PAST_EXECUTION_LEASE.multipliedBy(2)))
            );
            var stopped = new AtomicBoolean();
            var store = spy(f.store);
            // A stopped process cannot record an outcome, including from an error handler.
            doAnswer(call -> {
                if (stopped.get()) {
                    throw new ProcessStopped();
                }
                return call.callRealMethod();
            })
                .when(store)
                .commit(any(), any(), any(), anyBoolean());
            ExistingOrchestrationReceipts receipts = spy(f.receipts);
            doAnswer(call -> {
                stopped.set(true);
                if (receiptStored) {
                    call.callRealMethod();
                } else {
                    var saved = f.reviews.find(
                        state.reviews().get(STEP).reviewId(),
                        f.session.owner()
                    );
                    f.reviews.claim(saved, f.session.owner(), saved.version(), saved.digest());
                    f.reviews.actionStarted(
                        saved,
                        f.session.owner(),
                        saved.plan().actions().getFirst()
                    );
                }
                throw new ProcessStopped();
            })
                .when(receipts)
                .execute(any(), any());
            var review = state.reviews().get(STEP);
            var actions = new IntentPlanActions(
                store,
                receipts,
                f.mapper,
                f.validator,
                f.traces,
                f.ledger(),
                f.runner
            );
            assertThatThrownBy(() ->
                actions.confirm(
                    f.session,
                    state.planId(),
                    new AssistantProtocol.ConfirmationRequest(
                        AssistantProtocol.VERSION,
                        "confirmation.request",
                        UUID.randomUUID().toString(),
                        STEP,
                        review.reviewId().toString(),
                        state.revision(),
                        (long) review.version(),
                        review.digest()
                    )
                )
            ).isInstanceOf(ProcessStopped.class);
            f.restart();
        }

        /** Moves stored deadlines instead of waiting for the request and execution leases. */
        void passLeases() {
            var past = Timestamp.from(f.now.minus(PAST_EXECUTION_LEASE));
            f.jdbc.update(
                "update ai_orchestration_requests set lease_until=? where status='PENDING'",
                past
            );
            f.jdbc.update(
                "update ai_conversation_requests set lease_until=? where status='PENDING'",
                past
            );
            f.jdbc.update(
                "update ai_reviewed_plans set claimed_at=? where claimed_at is not null",
                past
            );
            new JdbcPlanStore(
                f.jdbc,
                f.mapper,
                new AiTaskProperties(),
                Clock.systemUTC()
            ).maintain();
        }

        void expire(UUID plan) throws Exception {
            var past = f.now.minus(Duration.ofSeconds(1));
            var state = (ObjectNode) f.mapper.readTree(storedState(plan));
            state.set("expiresAt", f.mapper.valueToTree(past));
            f.jdbc.update(
                "update ai_orchestrations set state_json=?,expires_at=?,updated_at=? where id=?",
                state.toString(),
                Timestamp.from(past),
                Timestamp.from(past),
                plan
            );
        }

        String storedState(UUID plan) {
            return f.jdbc.queryForObject(
                "select state_json from ai_orchestrations where id=?",
                String.class,
                plan
            );
        }

        void assertMatchesStorage(
            ConversationContracts.Detail displayed,
            UUID plan
        ) throws Exception {
            JsonNode stored = f.mapper.readTree(storedState(plan));
            assertThat(displayed.orchestration().path("planId").asText()).isEqualTo(
                plan.toString()
            );
            assertThat(displayed.orchestration().path("revision").asLong()).isEqualTo(
                f.jdbc.queryForObject(
                    "select revision from ai_orchestrations where id=?",
                    Long.class,
                    plan
                )
            );
            assertThat(displayed.orchestration().path("status")).isEqualTo(stored.path("status"));
            // Compare the wire text: stored numbers parse to a narrower JSON node type.
            assertThat(displayed.orchestration().path("steps").toString()).isEqualTo(
                stored.path("steps").toString()
            );
            assertMatchesRecovery(displayed, plan);
        }

        void assertMatchesRecovery(ConversationContracts.Detail displayed, UUID plan) {
            var direct = recovery.recovery(f.session.authorization(), plan);
            assertThat(displayed.orchestration().path("status").asText()).isEqualTo(
                direct.status().name()
            );
            assertThat(displayed.orchestration().path("revision").asLong()).isEqualTo(
                direct.revision()
            );
            assertThat(displayed.orchestration().path("pendingQuestion")).isEqualTo(
                f.mapper.valueToTree(direct.pendingQuestion())
            );
            if (direct.plan() != null) {
                assertThat(direct.plan().status()).isEqualTo(direct.status());
            }
        }
    }
}
