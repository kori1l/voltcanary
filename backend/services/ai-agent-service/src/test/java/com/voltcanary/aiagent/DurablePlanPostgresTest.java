package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.adapter.JdbcPlanStore;
import com.voltcanary.aiagent.conversation.AssistantTraces;
import com.voltcanary.aiagent.conversation.ConversationCompletion;
import com.voltcanary.aiagent.conversation.ConversationContracts;
import com.voltcanary.aiagent.conversation.ConversationStore;
import com.voltcanary.aiagent.dto.ActionExecutionResponse;
import com.voltcanary.aiagent.dto.ExecutePlanResponse;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.port.TraceStatus;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.settings.AiTaskProperties;
import com.voltcanary.aiagent.settings.ConversationProperties;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.test.LanguageFixtures;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoField;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Tag("docker")
@Testcontainers
@SpringBootTest(
    properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "app.ai.secrets.encryption-key=change_me_32_bytes_minimum_local_dev_key",
    }
)
@Tag("docker")
class DurablePlanPostgresTest {

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    JdbcPlanStore store;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ObjectMapper mapper;

    @Autowired
    ConversationStore conversations;

    @Autowired
    AssistantTraces traces;

    @Test
    void conversationMigrationAndPostgresRevisionLocksSurviveReplicaReads() throws Exception {
        var user = new AuthorizedPlanningContext.Scope(UUID.randomUUID(), UUID.randomUUID());
        UUID id = UUID.randomUUID();
        conversations.create(user, id);
        var request = new ConversationContracts.Submit(
            UUID.randomUUID(),
            0,
            "bus22 history",
            Map.of(),
            null,
            null,
            null,
            null,
            false,
            null
        );
        List<Callable<Boolean>> calls = new ArrayList<>();
        for (int index = 0; index < 12; index++) {
            calls.add(() -> conversations.begin(user, id, request, "same-payload").claimed());
        }
        try (var executor = Executors.newFixedThreadPool(6)) {
            int winners = 0;
            for (var answer : executor.invokeAll(calls)) {
                if (answer.get()) {
                    winners++;
                }
            }
            assertThat(winners).isEqualTo(1);
        }
        conversations.finish(
            user,
            id,
            request.requestId(),
            null,
            null,
            "Recorded failure",
            ConversationCompletion.FAILED
        );
        var before = conversations.messages(user, id, 0, 100).items();
        var replica = new ConversationStore(
            jdbc,
            new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource())),
            new ConversationProperties(),
            mapper,
            Clock.systemUTC()
        );
        assertThat(replica.messages(user, id, 0, 100).items()).isEqualTo(before);
        assertThat(replica.selected(user)).isEqualTo(id);
        assertThat(replica.get(user, id).revision()).isEqualTo(2);
        var correlation = traces.input(user, id, request.requestId());
        UUID attempt = UUID.randomUUID();
        traces.append(
            correlation,
            attempt,
            "MODEL_CALL",
            TraceStatus.STARTED,
            null,
            null,
            Map.of("model", "postgres-fixture")
        );
        traces.append(
            correlation,
            attempt,
            "MODEL_CALL",
            TraceStatus.FAILED,
            "FIXTURE_FAILURE",
            1L,
            Map.of("fieldPaths", List.of("dataRefs"))
        );
        assertThat(traces.read(user, id, request.requestId(), 0, 100).items()).hasSize(2);
    }

    @Test
    void parallelReplicasClaimOnceAndRestartReadsTheSameResultAndStableKey() throws Exception {
        var scope = new AuthorizedPlanningContext.Scope(UUID.randomUUID(), UUID.randomUUID());
        var plan = plan(scope);
        var saved = store.save(
            plan,
            new AuthorizedPlanningContext.Prepared(scope, Map.of(), List.of())
        );
        var replica = new JdbcPlanStore(jdbc, mapper, new AiTaskProperties(), Clock.systemUTC());
        List<Callable<Boolean>> calls = new ArrayList<>();
        for (int index = 0; index < 12; index++) {
            PlanStore worker = index % 2 == 0 ? store : replica;
            calls.add(() -> worker.claim(saved, scope, 1, saved.digest()));
        }
        try (var executor = Executors.newFixedThreadPool(6)) {
            int winners = 0;
            for (var answer : executor.invokeAll(calls)) {
                if (answer.get()) {
                    winners++;
                }
            }
            assertThat(winners).isEqualTo(1);
        }
        var action = plan.actions().getFirst();
        store.actionStarted(saved, scope, action);
        var result = new ActionExecutionResponse(
            action.id(),
            action.tool().name(),
            ActionExecutionStatus.SUCCESS,
            Map.of("deviceId", UUID.randomUUID()),
            null
        );
        store.actionFinished(saved, scope, result);
        var execution = new ExecutePlanResponse(
            plan.id(),
            ReviewedPlanStatus.SUCCESS,
            List.of(result)
        );
        store.finish(saved, scope, execution);
        var recovered = replica.find(plan.id(), scope);
        assertThat(recovered.status()).isEqualTo(ReviewedPlanStatus.SUCCESS);
        assertThat(recovered.execution().actions().getFirst().result()).containsKey("deviceId");
        UUID conversation = conversations.create(scope, UUID.randomUUID()).id();
        var request = new ConversationContracts.Submit(
            UUID.randomUUID(),
            0,
            "Create fixture",
            Map.of(),
            null,
            null,
            null,
            null,
            false,
            null
        );
        conversations.begin(scope, conversation, request, "fixture");
        conversations.finish(
            scope,
            conversation,
            request.requestId(),
            plan.id(),
            null,
            "Review",
            ConversationCompletion.COMPLETED
        );
        assertThat(conversations.resources(scope, conversation))
            .singleElement()
            .satisfies(resource -> {
                assertThat(resource.deviceId().toString()).isEqualTo(
                    result.result().get("deviceId").toString()
                );
                assertThat(resource.reviewId()).isEqualTo(plan.id());
                assertThat(resource.actionId()).isEqualTo(action.id());
            });
        assertThat(replica.claim(recovered, scope, 1, saved.digest())).isFalse();
        assertThat(
            jdbc.queryForObject(
                "select idempotency_key from ai_plan_actions where plan_id=?",
                String.class,
                plan.id()
            )
        ).isEqualTo(PlanStore.actionKey(scope, plan.id(), 1, action.id()));
        assertThatThrownBy(() ->
            store.find(
                plan.id(),
                new AuthorizedPlanningContext.Scope(UUID.randomUUID(), scope.accountId())
            )
        ).isInstanceOfSatisfying(ApplicationFailure.class, error ->
            assertThat(error.kind()).isEqualTo(FailureKind.NOT_FOUND)
        );
        assertThatThrownBy(() -> store.claim(recovered, scope, 2, saved.digest())).isInstanceOf(
            ApplicationFailure.class
        );
        assertThatThrownBy(() -> store.claim(recovered, scope, 1, "changed")).isInstanceOf(
            ApplicationFailure.class
        );
    }

    @Test
    void continuationInputIsDurableAndScopedAcrossRepositoryInstances() {
        var scope = new AuthorizedPlanningContext.Scope(UUID.randomUUID(), UUID.randomUUID());
        var plan = plan(scope);
        var input = Map.<String, Object>of(
            "_clarification",
            Map.of(
                "round",
                1,
                "input",
                Map.of("deviceIds", List.of(UUID.randomUUID().toString())),
                "answers",
                List.of(
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "DurablePlanPostgresTest.sample1"
                    )
                )
            )
        );
        store.save(plan, new AuthorizedPlanningContext.Prepared(scope, input, List.of()));
        var replica = new JdbcPlanStore(jdbc, mapper, new AiTaskProperties(), Clock.systemUTC());
        assertThat(replica.context(plan.id(), scope)).isEqualTo(input);
        assertThatThrownBy(() ->
            replica.context(
                plan.id(),
                new AuthorizedPlanningContext.Scope(UUID.randomUUID(), scope.accountId())
            )
        ).isInstanceOf(ApplicationFailure.class);
    }

    @Test
    void expiryAndInterruptedMutationNeverResetToAnExecutableReadyState() {
        var scope = new AuthorizedPlanningContext.Scope(UUID.randomUUID(), UUID.randomUUID());
        var first = store.save(
            plan(scope),
            new AuthorizedPlanningContext.Prepared(scope, Map.of(), List.of())
        );
        jdbc.update(
            "update ai_reviewed_plans set expires_at=? where id=?",
            Timestamp.from(Instant.now().minusSeconds(1)),
            first.plan().id()
        );
        var expired = store.find(first.plan().id(), scope);
        assertThat(expired.status()).isEqualTo(ReviewedPlanStatus.EXPIRED);
        assertThatThrownBy(() -> store.claim(expired, scope, 1, expired.digest())).isInstanceOf(
            ApplicationFailure.class
        );
        var second = store.save(
            plan(scope),
            new AuthorizedPlanningContext.Prepared(scope, Map.of(), List.of())
        );
        assertThat(store.claim(second, scope, 1, second.digest())).isTrue();
        store.actionStarted(second, scope, second.plan().actions().getFirst());
        jdbc.update(
            "update ai_reviewed_plans set claimed_at=? where id=?",
            Timestamp.from(Instant.now().minusSeconds(660)),
            second.plan().id()
        );
        store.maintain();
        var unknown = store.find(second.plan().id(), scope);
        assertThat(unknown.status()).isEqualTo(ReviewedPlanStatus.UNKNOWN);
        assertThat(store.actionResults(unknown.plan()).getFirst().status()).isEqualTo(
            ActionExecutionStatus.UNKNOWN
        );
        assertThat(store.claim(unknown, scope, 1, unknown.digest())).isFalse();
        assertThat(store.claimReconciliation(unknown, scope)).isTrue();
        assertThat(store.claimReconciliation(unknown, scope)).isFalse();
        assertThat(
            jdbc.queryForObject(
                "select idempotency_key from ai_plan_actions where plan_id=?",
                String.class,
                second.plan().id()
            )
        ).isEqualTo(
            PlanStore.actionKey(
                scope,
                second.plan().id(),
                1,
                second.plan().actions().getFirst().id()
            )
        );
    }

    @Test
    void nativeReviewLeaseIsNeverExtendedAndExpiredUnknownInspectionClaimsOnce() throws Exception {
        var scope = new AuthorizedPlanningContext.Scope(UUID.randomUUID(), UUID.randomUUID());
        var original = plan(scope);
        var nativePlan = new AgentPlan(
            original.id(),
            original.userId(),
            original.userMessage(),
            original.summary(),
            original.explanation(),
            original.safetyNotes(),
            List.of(
                new AgentAction(
                    UUID.randomUUID(),
                    AgentTool.CREATE_NATIVE_TABLE,
                    "Create table",
                    "Reviewed table",
                    true,
                    Map.of()
                )
            ),
            original.createdAt()
        );
        Instant ownerExpiry = Instant.now()
            .plusSeconds(60)
            .with(ChronoField.NANO_OF_SECOND, 123456789);
        var prepared = new AuthorizedPlanningContext.Prepared(scope, Map.of(), List.of());
        var saved = store.saveBounded(nativePlan, prepared, ownerExpiry);
        assertThat(saved.expiresAt()).isEqualTo(ownerExpiry.truncatedTo(ChronoUnit.MICROS));
        assertThat(store.claimNativeReceiptInspection(saved, scope)).isFalse();
        jdbc.update(
            "update ai_reviewed_plans set status='UNKNOWN',expires_at=? where id=?",
            Timestamp.from(Instant.now().minusSeconds(1)),
            saved.plan().id()
        );
        var unknown = store.find(saved.plan().id(), scope);
        assertThat(store.claimReconciliation(unknown, scope)).isFalse();
        var otherScope = new AuthorizedPlanningContext.Scope(UUID.randomUUID(), scope.accountId());
        assertThat(store.claimNativeReceiptInspection(unknown, otherScope)).isFalse();
        List<Callable<Boolean>> calls = new ArrayList<>();
        for (int index = 0; index < 12; index++) {
            calls.add(() -> store.claimNativeReceiptInspection(unknown, scope));
        }
        try (var executor = Executors.newFixedThreadPool(6)) {
            int winners = 0;
            for (var answer : executor.invokeAll(calls)) {
                if (answer.get()) {
                    winners++;
                }
            }
            assertThat(winners).isEqualTo(1);
        }
        assertThat(store.find(saved.plan().id(), scope).expiresAt()).isEqualTo(unknown.expiresAt());
        assertThatThrownBy(() ->
            store.saveBounded(plan(scope), prepared, Instant.now().minusSeconds(1))
        ).isInstanceOf(ApplicationFailure.class);
        var legacy = store.save(plan(scope), prepared);
        assertThatThrownBy(() -> store.claimNativeReceiptInspection(legacy, scope)).isInstanceOf(
            IllegalArgumentException.class
        );
    }

    @Test
    void journalReadsTypedPendingStatesAndRejectsAnUnknownDatabaseState() {
        var scope = new AuthorizedPlanningContext.Scope(UUID.randomUUID(), UUID.randomUUID());
        var plan = plan(scope);
        var saved = store.save(
            plan,
            new AuthorizedPlanningContext.Prepared(scope, Map.of(), List.of())
        );
        assertThat(saved.status()).isEqualTo(ReviewedPlanStatus.READY);
        assertThat(store.actionResults(plan).getFirst().status()).isEqualTo(
            ActionExecutionStatus.READY
        );
        assertThat(store.claim(saved, scope, saved.version(), saved.digest())).isTrue();
        store.actionStarted(saved, scope, plan.actions().getFirst());
        assertThat(store.find(plan.id(), scope).status()).isEqualTo(ReviewedPlanStatus.RUNNING);
        assertThat(store.actionResults(plan).getFirst().status()).isEqualTo(
            ActionExecutionStatus.RUNNING
        );
        jdbc.update("update ai_reviewed_plans set status='UNSUPPORTED' where id=?", plan.id());
        try {
            assertThatThrownBy(() -> store.find(plan.id(), scope)).isInstanceOf(
                IllegalArgumentException.class
            );
        } finally {
            jdbc.update("update ai_reviewed_plans set status='RUNNING' where id=?", plan.id());
        }
    }

    private AgentPlan plan(AuthorizedPlanningContext.Scope scope) {
        return new AgentPlan(
            UUID.randomUUID(),
            scope.userId(),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DurablePlanPostgresTest.sample2"
            ),
            "Review",
            "Explicit review",
            List.of(),
            List.of(
                new AgentAction(
                    UUID.randomUUID(),
                    AgentTool.CREATE_DEVICE,
                    "Create",
                    "One device",
                    true,
                    Map.of("name", "Fixture", "type", "FRIDGE")
                )
            ),
            Instant.now()
        );
    }
}
