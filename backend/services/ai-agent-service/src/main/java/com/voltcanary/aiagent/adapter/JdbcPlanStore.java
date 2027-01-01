package com.voltcanary.aiagent.adapter;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.dto.ActionExecutionResponse;
import com.voltcanary.aiagent.dto.ExecutePlanResponse;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.ResourceRef;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Scope;
import com.voltcanary.aiagent.service.DeviceGroup;
import com.voltcanary.aiagent.settings.AiTaskProperties;
import java.security.MessageDigest;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Not a {@code @Repository}: its translation would replace the argument and state failures that
 * callers handle. JdbcTemplate already translates the database failures.
 */
@Component
public class JdbcPlanStore implements PlanStore {

    private static final int INITIAL_REVIEW_VERSION = 1;
    private static final int SINGLE_REVIEW_ACTION_COUNT = 1;
    private static final int CLAIMED_ROW_COUNT = 1;
    private static final int UNCHANGED_ROW_COUNT = 0;
    private static final Duration MINIMUM_RETENTION = Duration.ofDays(30);
    private static final Duration EXECUTION_LEASE = Duration.ofMinutes(10);
    private static final String PAYLOAD_DIGEST_ALGORITHM = "SHA-256";
    private static final String ACTION_OUTCOME_EVENT_PREFIX = "ACTION_";
    private static final String EXECUTION_OUTCOME_EVENT_PREFIX = "EXECUTION_";
    /** Shown for a stored action that the stored plan no longer contains. */
    private static final String UNKNOWN_TOOL = "UNKNOWN";

    private enum AuditEvent {
        PREPARED,
        EXECUTION_CLAIMED,
        ACTION_STARTED,
        ACTION_RETRIED,
        RECONCILIATION_CLAIMED,
        RECEIPT_INSPECTION_CLAIMED,
        REVIEW_CONFIRMED,
    }

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final Duration expiry;
    private final Duration retention;

    public JdbcPlanStore(
        JdbcTemplate jdbc,
        ObjectMapper mapper,
        AiTaskProperties properties,
        Clock clock
    ) {
        this.clock = clock;
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.expiry = properties.getExpiry();
        Duration retention = properties.getRetention();
        this.retention = retention.compareTo(MINIMUM_RETENTION) < 0 ? MINIMUM_RETENTION : retention;
    }

    @Override
    @Transactional
    public Stored save(AgentPlan plan, AuthorizedPlanningContext.Prepared context) {
        return saveChecked(plan, context, null);
    }

    @Override
    @Transactional
    public Stored saveBounded(
        AgentPlan plan,
        AuthorizedPlanningContext.Prepared context,
        Instant ownerExpiresAt
    ) {
        return saveChecked(plan, context, Objects.requireNonNull(ownerExpiresAt));
    }

    private Stored saveChecked(
        AgentPlan plan,
        AuthorizedPlanningContext.Prepared context,
        Instant ownerExpiresAt
    ) {
        Instant now = clock.instant();
        String digest = digest(plan.actions());
        Instant expires = now.plus(expiry);
        if (ownerExpiresAt != null && ownerExpiresAt.isBefore(expires)) {
            expires = ownerExpiresAt;
        }
        if (ownerExpiresAt != null) {
            expires = expires.truncatedTo(ChronoUnit.MICROS);
        }
        if (!expires.isAfter(now)) {
            throw AiAgentFailure.OWNING_REVIEW_EXPIRED.because(
                "Owning review expired; prepare again"
            );
        }
        ReviewedPlanStatus status = plan.actions().isEmpty()
            ? ReviewedPlanStatus.NEEDS_INPUT
            : ReviewedPlanStatus.READY;
        jdbc.update(
            """
            insert into ai_reviewed_plans(id,user_id,account_id,version,payload_digest,plan_json,context_json,
            status,created_at,expires_at,updated_at,retain_until) values(?,?,?,?,?,?,?,?,?,?,?,?)
            """,
            plan.id(),
            plan.userId(),
            context.scope().accountId(),
            INITIAL_REVIEW_VERSION,
            digest,
            json(plan),
            json(context.context()),
            status.name(),
            time(now),
            time(expires),
            time(now),
            time(expires.plus(retention))
        );
        jdbc.batchUpdate(
            "insert into ai_plan_references(plan_id,ref,kind,resource_id,summary_json) values(?,?,?,?,?)",
            context
                .refs()
                .stream()
                .map(ref -> new Object[] {
                    plan.id(),
                    ref.ref(),
                    ref.kind().wireValue(),
                    ref.resourceId(),
                    json(ref.summary()),
                })
                .toList()
        );
        var actions = new ArrayList<Object[]>();
        for (AgentAction action : plan.actions()) {
            actions.add(new Object[] {
                plan.id(),
                action.id(),
                actions.size(),
                PlanStore.actionKey(
                    context.scope(),
                    plan.id(),
                    INITIAL_REVIEW_VERSION,
                    action.id()
                ),
                ActionExecutionStatus.READY.name(),
                time(now),
            });
        }
        jdbc.batchUpdate(
            """
            insert into ai_plan_actions(plan_id,action_id,action_order,idempotency_key,status,updated_at)
            values(?,?,?,?,?,?)
            """,
            actions
        );
        audit(plan, context.scope(), null, AuditEvent.PREPARED.name());
        return find(plan.id(), context.scope());
    }

    @Override
    public Stored find(UUID id, Scope scope) {
        List<Stored> result = jdbc.query(
            "select * from ai_reviewed_plans where id=? and user_id=? and account_id=?",
            (row, index) -> stored(row, scope, List.of()),
            id,
            scope.userId(),
            scope.accountId()
        );
        if (result.isEmpty()) {
            throw AiAgentFailure.PLAN_NOT_FOUND.because("Plan not found");
        }
        List<ResourceRef> refs = jdbc.query(
            "select * from ai_plan_references where plan_id=? order by ref",
            (row, index) ->
                new ResourceRef(
                    row.getString("ref"),
                    PlanningResourceKind.fromWire(row.getString("kind")),
                    row.getString("resource_id"),
                    parseMap(row.getString("summary_json"))
                ),
            id
        );
        Stored saved = result.getFirst();
        return new Stored(
            saved.plan(),
            saved.accountId(),
            saved.version(),
            saved.digest(),
            saved.expiresAt(),
            saved.status(),
            saved.execution(),
            refs
        );
    }

    @Override
    public Optional<HistoryEntry> historyEntry(UUID id, Scope scope) {
        return jdbc
            .query(
                "select * from ai_reviewed_plans where id=? and user_id=? and account_id=?",
                (row, index) ->
                    new HistoryEntry(
                        stored(row, scope, List.of()),
                        parseMap(row.getString("context_json"))
                    ),
                id,
                scope.userId(),
                scope.accountId()
            )
            .stream()
            .findFirst();
    }

    private Stored stored(ResultSet row, Scope scope, List<ResourceRef> refs) throws SQLException {
        var status = ReviewedPlanStatus.valueOf(row.getString("status"));
        Instant expiresAt = row.getTimestamp("expires_at").toInstant();
        String execution = row.getString("result_json");
        return new Stored(
            parse(row.getString("plan_json"), AgentPlan.class),
            scope.accountId(),
            row.getInt("version"),
            row.getString("payload_digest"),
            expiresAt,
            !expiresAt.isAfter(clock.instant()) && status.awaitingExecution()
                ? ReviewedPlanStatus.EXPIRED
                : status,
            execution == null ? null : parse(execution, ExecutePlanResponse.class),
            refs
        );
    }

    @Override
    public Map<String, Object> context(UUID id, Scope scope) {
        var values = jdbc.query(
            "select context_json from ai_reviewed_plans where id=? and user_id=? and account_id=?",
            (row, index) -> parseMap(row.getString("context_json")),
            id,
            scope.userId(),
            scope.accountId()
        );
        if (values.isEmpty()) {
            throw AiAgentFailure.PLAN_NOT_FOUND.because("Plan not found");
        }
        return values.getFirst();
    }

    @Override
    @Transactional
    public boolean claim(Stored saved, Scope scope, Integer version, String digest) {
        if (
            (version != null && version != saved.version()) ||
            (digest != null && !digest.equals(saved.digest()))
        ) {
            throw AiAgentFailure.PLAN_VERSION_CHANGED.because("Reviewed plan version changed");
        }
        if (saved.status() == ReviewedPlanStatus.EXPIRED) {
            throw AiAgentFailure.PLAN_EXPIRED.because("Plan expired; prepare again");
        }
        if (saved.status() == ReviewedPlanStatus.NEEDS_INPUT) {
            throw AiAgentFailure.CLARIFICATION_REQUIRED.because("Clarification required");
        }
        int claimed = jdbc.update(
            """
            update ai_reviewed_plans set status=?,claimed_at=?,updated_at=?
            where id=? and user_id=? and account_id=? and version=? and payload_digest=?
            and status=? and expires_at>?
            """,
            ReviewedPlanStatus.RUNNING.name(),
            time(clock.instant()),
            time(clock.instant()),
            saved.plan().id(),
            scope.userId(),
            scope.accountId(),
            saved.version(),
            saved.digest(),
            ReviewedPlanStatus.READY.name(),
            time(clock.instant())
        );
        if (claimed == CLAIMED_ROW_COUNT) {
            audit(saved.plan(), scope, null, AuditEvent.EXECUTION_CLAIMED.name());
        }
        return claimed == CLAIMED_ROW_COUNT;
    }

    @Override
    @Transactional
    public void actionStarted(Stored saved, Scope scope, AgentAction action) {
        jdbc.update(
            "update ai_plan_actions set status=?,updated_at=? where plan_id=? and action_id=? and status=?",
            ActionExecutionStatus.RUNNING.name(),
            time(clock.instant()),
            saved.plan().id(),
            action.id(),
            ActionExecutionStatus.READY.name()
        );
        audit(saved.plan(), scope, action.id(), AuditEvent.ACTION_STARTED.name());
    }

    @Override
    @Transactional
    public void actionRetried(Stored saved, Scope scope, AgentAction action) {
        jdbc.update(
            """
            update ai_plan_actions set status=?,result_json=null,updated_at=?
            where plan_id=? and action_id=? and status<>?
            """,
            ActionExecutionStatus.RUNNING.name(),
            time(clock.instant()),
            saved.plan().id(),
            action.id(),
            ActionExecutionStatus.SUCCESS.name()
        );
        audit(saved.plan(), scope, action.id(), AuditEvent.ACTION_RETRIED.name());
    }

    @Override
    @Transactional
    public boolean claimReconciliation(Stored saved, Scope scope) {
        if (
            saved.status() != ReviewedPlanStatus.UNKNOWN &&
            !DeviceGroup.resumable(saved.plan(), saved.status())
        ) {
            return false;
        }
        int claimed = jdbc.update(
            """
            update ai_reviewed_plans set status=?,result_json=null,claimed_at=?,updated_at=?
            where id=? and user_id=? and account_id=? and version=? and payload_digest=?
            and status=? and expires_at>?
            """,
            ReviewedPlanStatus.RUNNING.name(),
            time(clock.instant()),
            time(clock.instant()),
            saved.plan().id(),
            scope.userId(),
            scope.accountId(),
            saved.version(),
            saved.digest(),
            saved.status().name(),
            time(clock.instant())
        );
        if (claimed == CLAIMED_ROW_COUNT) {
            audit(saved.plan(), scope, null, AuditEvent.RECONCILIATION_CLAIMED.name());
        }
        return claimed == CLAIMED_ROW_COUNT;
    }

    @Override
    @Transactional
    public boolean claimNativeReceiptInspection(Stored saved, Scope scope) {
        if (
            saved.plan().actions().size() != SINGLE_REVIEW_ACTION_COUNT ||
            !Set.of(AgentTool.CREATE_NATIVE_TABLE, AgentTool.UPDATE_VEHICLE_MONITORING).contains(
                saved.plan().actions().getFirst().tool()
            )
        ) {
            throw new IllegalArgumentException("Native receipt inspection required");
        }
        int claimed = jdbc.update(
            """
            update ai_reviewed_plans set status=?,result_json=null,claimed_at=?,updated_at=?
            where id=? and user_id=? and account_id=? and version=? and payload_digest=? and status=?
            """,
            ReviewedPlanStatus.RUNNING.name(),
            time(clock.instant()),
            time(clock.instant()),
            saved.plan().id(),
            scope.userId(),
            scope.accountId(),
            saved.version(),
            saved.digest(),
            ReviewedPlanStatus.UNKNOWN.name()
        );
        if (claimed == CLAIMED_ROW_COUNT) {
            audit(saved.plan(), scope, null, AuditEvent.RECEIPT_INSPECTION_CLAIMED.name());
        }
        return claimed == CLAIMED_ROW_COUNT;
    }

    @Override
    @Transactional
    public void actionFinished(Stored saved, Scope scope, ActionExecutionResponse result) {
        jdbc.update(
            "update ai_plan_actions set status=?,result_json=?,updated_at=? where plan_id=? and action_id=?",
            result.status().name(),
            json(result),
            time(clock.instant()),
            saved.plan().id(),
            result.actionId()
        );
        audit(
            saved.plan(),
            scope,
            result.actionId(),
            ACTION_OUTCOME_EVENT_PREFIX + result.status()
        );
    }

    @Override
    @Transactional
    public void finish(Stored saved, Scope scope, ExecutePlanResponse result) {
        jdbc.update(
            "update ai_reviewed_plans set status=?,result_json=?,updated_at=? where id=? and user_id=? and account_id=? and status=?",
            result.status().name(),
            json(result),
            time(clock.instant()),
            saved.plan().id(),
            scope.userId(),
            scope.accountId(),
            ReviewedPlanStatus.RUNNING.name()
        );
        audit(saved.plan(), scope, null, EXECUTION_OUTCOME_EVENT_PREFIX + result.status());
    }

    @Override
    public List<ActionExecutionResponse> actionResults(AgentPlan plan) {
        return jdbc.query(
            "select action_id,status,result_json from ai_plan_actions where plan_id=? order by action_order",
            (row, index) -> {
                String result = row.getString("result_json");
                if (result != null) {
                    return parse(result, ActionExecutionResponse.class);
                }
                UUID id = row.getObject("action_id", UUID.class);
                String tool = plan
                    .actions()
                    .stream()
                    .filter(action -> action.id().equals(id))
                    .map(action -> action.tool().name())
                    .findFirst()
                    .orElse(UNKNOWN_TOOL);
                return new ActionExecutionResponse(
                    id,
                    tool,
                    ActionExecutionStatus.valueOf(row.getString("status")),
                    Map.of(),
                    null
                );
            },
            plan.id()
        );
    }

    @Scheduled(
        fixedDelayString = "${app.ai.tasks.cleanup-delay:60000}",
        initialDelayString = "${app.ai.tasks.cleanup-delay:60000}"
    )
    @Transactional
    public void maintain() {
        Instant now = clock.instant();
        // Never reset an interrupted mutation to READY: the domain may already have committed it.
        jdbc.update(
            "update ai_reviewed_plans set status=?,updated_at=? where status=? and claimed_at<?",
            ReviewedPlanStatus.UNKNOWN.name(),
            time(now),
            ReviewedPlanStatus.RUNNING.name(),
            time(now.minus(EXECUTION_LEASE))
        );
        jdbc.update(
            "update ai_plan_actions set status=?,updated_at=? where status=? and plan_id in (select id from ai_reviewed_plans where status=?)",
            ActionExecutionStatus.UNKNOWN.name(),
            time(now),
            ActionExecutionStatus.RUNNING.name(),
            ReviewedPlanStatus.UNKNOWN.name()
        );
        jdbc.update(
            "delete from ai_reviewed_plans where retain_until<? and status<>?",
            time(now),
            ReviewedPlanStatus.RUNNING.name()
        );
    }

    @Override
    public void recordConfirmation(Stored saved, Scope scope) {
        audit(saved.plan(), scope, null, AuditEvent.REVIEW_CONFIRMED.name());
    }

    @Override
    @Transactional
    public void invalidate(UUID id, Scope scope) {
        find(id, scope);
        int changed = jdbc.update(
            "update ai_reviewed_plans set status=?,updated_at=? where id=? and user_id=? and account_id=? and status=?",
            ReviewedPlanStatus.SUPERSEDED.name(),
            time(clock.instant()),
            id,
            scope.userId(),
            scope.accountId(),
            ReviewedPlanStatus.READY.name()
        );
        if (changed == UNCHANGED_ROW_COUNT && find(id, scope).status().executionStarted()) {
            throw AiAgentFailure.PLAN_ALREADY_STARTED.because("Review execution already started");
        }
    }

    @Override
    @Transactional
    public boolean reinstate(Stored saved, Scope scope) {
        var now = time(clock.instant());
        jdbc.update(
            """
            update ai_reviewed_plans set status=?,updated_at=?
            where id=? and user_id=? and account_id=? and status=? and expires_at>?
            """,
            ReviewedPlanStatus.READY.name(),
            now,
            saved.plan().id(),
            scope.userId(),
            scope.accountId(),
            ReviewedPlanStatus.SUPERSEDED.name(),
            now
        );
        return find(saved.plan().id(), scope).status() == ReviewedPlanStatus.READY;
    }

    private void audit(AgentPlan plan, Scope scope, UUID action, String event) {
        jdbc.update(
            "insert into ai_plan_audit(id,plan_id,user_id,account_id,version,action_id,event_type,model_config_id,created_at) values(?,?,?,?,?,?,?,?,?)",
            UUID.randomUUID(),
            plan.id(),
            scope.userId(),
            scope.accountId(),
            INITIAL_REVIEW_VERSION,
            action,
            event,
            plan.modelConfigId(),
            time(clock.instant())
        );
    }

    private String digest(Object value) {
        try {
            byte[] canonical = mapper
                .writer()
                .with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .writeValueAsBytes(value);
            return HexFormat.of().formatHex(
                MessageDigest.getInstance(PAYLOAD_DIGEST_ALGORITHM).digest(canonical)
            );
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot encode reviewed plan", failure);
        }
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot encode plan state", failure);
        }
    }

    private <T> T parse(String value, Class<T> type) {
        try {
            return mapper.readValue(value, type);
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot read plan state", failure);
        }
    }

    private Map<String, Object> parseMap(String value) {
        try {
            return mapper.readValue(value, new TypeReference<Map<String, Object>>() {});
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot read reference state", failure);
        }
    }

    private static Timestamp time(Instant value) {
        return Timestamp.from(value);
    }
}
