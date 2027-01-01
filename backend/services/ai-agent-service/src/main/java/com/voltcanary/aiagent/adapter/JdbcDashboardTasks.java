package com.voltcanary.aiagent.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.domain.DashboardTaskState;
import com.voltcanary.aiagent.domain.DashboardTurn;
import com.voltcanary.aiagent.port.DashboardTasks;
import com.voltcanary.aiagent.settings.AiTaskProperties;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Repository
public class JdbcDashboardTasks implements DashboardTasks {

    private static final int MATCHED_TASK_COUNT = 1;
    private static final long CLEANUP_DELAY_MILLIS = 60_000L;
    private static final String CLEANUP_DELAY =
        "${app.ai.tasks.cleanup-delay:" + CLEANUP_DELAY_MILLIS + "}";

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Duration retention;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public JdbcDashboardTasks(
        JdbcTemplate jdbc,
        ObjectMapper mapper,
        AiTaskProperties properties,
        PlatformTransactionManager transactionManager,
        Clock clock
    ) {
        this.clock = clock;
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.retention =
            properties.getRetention().compareTo(AiTaskProperties.MIN_RETENTION) < 0
                ? AiTaskProperties.MIN_RETENTION
                : properties.getRetention();
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Override
    public Optional<DashboardTurn> request(UUID userId, UUID accountId, UUID requestId) {
        return jdbc
            .query(
                "select turn_json from ai_dashboard_turns where user_id=? and account_id=? and request_id=?",
                (row, index) -> read(row.getString(1), DashboardTurn.class),
                userId,
                accountId,
                requestId
            )
            .stream()
            .findFirst();
    }

    @Override
    public DashboardTaskState find(UUID userId, UUID accountId, UUID taskId, UUID branchId) {
        var state = jdbc
            .query(
                "select state_json from ai_dashboard_tasks where user_id=? and account_id=? and task_id=? and branch_id=?",
                (row, index) -> read(row.getString(1), DashboardTaskState.class),
                userId,
                accountId,
                taskId,
                branchId
            )
            .stream()
            .findFirst()
            .orElseThrow(() ->
                AiAgentFailure.DASHBOARD_TASK_NOT_FOUND.because("Dashboard task not found")
            );
        if (!state.expiresAt().isAfter(clock.instant())) {
            throw AiAgentFailure.DASHBOARD_TASK_EXPIRED.because("Dashboard task expired");
        }
        return state;
    }

    @Override
    public Optional<DashboardTurn> review(UUID userId, UUID accountId, UUID reviewId) {
        return jdbc
            .query(
                "select turn_json from ai_dashboard_turns where user_id=? and account_id=? and review_id=?",
                (row, index) -> read(row.getString(1), DashboardTurn.class),
                userId,
                accountId,
                reviewId
            )
            .stream()
            .findFirst();
    }

    @Override
    @Transactional
    public DashboardTaskState accept(
        DashboardTaskState state,
        DashboardTurn turn,
        Long expectedRevision,
        boolean newBranch
    ) {
        if (expectedRevision != null && expectedRevision != state.revision()) {
            throw AiAgentFailure.DASHBOARD_TASK_CONFLICT.because("Dashboard task revision changed");
        }
        if (!state.expiresAt().isAfter(clock.instant())) {
            throw AiAgentFailure.DASHBOARD_TASK_EXPIRED.because("Dashboard task expired");
        }
        if (state.activeTurnId() != null) {
            throw AiAgentFailure.DASHBOARD_TASK_CONFLICT.because("Dashboard turn in progress");
        }
        DashboardTaskState accepted;
        try {
            accepted = state.begin(turn.turnId(), turn.message());
        } catch (IllegalArgumentException failure) {
            throw AiAgentFailure.DASHBOARD_TASK_TOO_LONG.because(
                "Split work after thirty continuations"
            );
        }
        try {
            if (newBranch) {
                jdbc.update(
                    """
                    insert into ai_dashboard_tasks(branch_id,task_id,user_id,account_id,revision,state_json,
                    active_turn_id,expires_at,retain_until,updated_at) values(?,?,?,?,?,?,null,?,?,?)
                    """,
                    state.branchId(),
                    state.taskId(),
                    state.userId(),
                    state.accountId(),
                    state.revision(),
                    json(state),
                    time(state.expiresAt()),
                    time(state.expiresAt().plus(retention)),
                    time(clock.instant())
                );
            }
            int changed = jdbc.update(
                """
                update ai_dashboard_tasks set revision=?,state_json=?,active_turn_id=?,updated_at=?
                where branch_id=? and user_id=? and account_id=? and revision=? and active_turn_id is null
                """,
                accepted.revision(),
                json(accepted),
                turn.turnId(),
                time(clock.instant()),
                state.branchId(),
                state.userId(),
                state.accountId(),
                state.revision()
            );
            if (changed != MATCHED_TASK_COUNT) {
                throw AiAgentFailure.DASHBOARD_TASK_CONFLICT.because(
                    "Dashboard task revision changed"
                );
            }
            jdbc.update(
                """
                insert into ai_dashboard_turns(turn_id,request_id,user_id,account_id,branch_id,payload_hash,
                revision,status,review_id,turn_json,lease_until) values(?,?,?,?,?,?,?,?,null,?,?)
                """,
                turn.turnId(),
                turn.requestId(),
                turn.userId(),
                turn.accountId(),
                turn.branchId(),
                turn.payloadHash(),
                accepted.revision(),
                DashboardTurn.Status.PENDING.name(),
                json(turn),
                time(turn.leaseUntil())
            );
            return accepted;
        } catch (DuplicateKeyException duplicate) {
            throw AiAgentFailure.DASHBOARD_TASK_CONFLICT.because(
                "Dashboard request already accepted"
            );
        }
    }

    @Override
    @Transactional
    public void checkpoint(DashboardTaskState state) {
        int changed = jdbc.update(
            """
            update ai_dashboard_tasks set state_json=?,updated_at=? where branch_id=? and user_id=?
            and account_id=? and revision=? and active_turn_id=?
            """,
            json(state),
            time(clock.instant()),
            state.branchId(),
            state.userId(),
            state.accountId(),
            state.revision(),
            state.activeTurnId()
        );
        if (changed != MATCHED_TASK_COUNT) {
            throw AiAgentFailure.DASHBOARD_TASK_CONFLICT.because(
                "Dashboard turn is no longer active"
            );
        }
    }

    @Override
    @Transactional
    public void finish(DashboardTaskState state, DashboardTurn turn) {
        int changed = jdbc.update(
            """
            update ai_dashboard_tasks set state_json=?,active_turn_id=null,updated_at=?
            where branch_id=? and user_id=? and account_id=? and revision=? and active_turn_id=?
            """,
            json(state),
            time(clock.instant()),
            state.branchId(),
            state.userId(),
            state.accountId(),
            state.revision(),
            turn.turnId()
        );
        if (changed != MATCHED_TASK_COUNT) {
            throw AiAgentFailure.DASHBOARD_TASK_CONFLICT.because(
                "Dashboard turn is no longer active"
            );
        }
        jdbc.update(
            "update ai_dashboard_turns set status=?,review_id=?,turn_json=? where turn_id=? and status=?",
            turn.status().name(),
            turn.reviewId(),
            json(turn),
            turn.turnId(),
            DashboardTurn.Status.PENDING.name()
        );
    }

    @Scheduled(fixedDelayString = CLEANUP_DELAY, initialDelayString = CLEANUP_DELAY)
    public void recoverInterrupted() {
        var turns = jdbc.query(
            "select turn_json from ai_dashboard_turns where status=? and lease_until<?",
            (row, index) -> read(row.getString(1), DashboardTurn.class),
            DashboardTurn.Status.PENDING.name(),
            time(clock.instant())
        );
        for (var turn : turns) {
            transactions.executeWithoutResult(transaction -> {
                var values = jdbc.query(
                    "select state_json from ai_dashboard_tasks where branch_id=? and active_turn_id=? for update",
                    (row, index) -> read(row.getString(1), DashboardTaskState.class),
                    turn.branchId(),
                    turn.turnId()
                );
                if (values.isEmpty()) {
                    return;
                }
                var failed = values.getFirst().finish(null, false, "INTERRUPTED");
                finish(
                    failed,
                    new DashboardTurn(
                        turn.turnId(),
                        turn.requestId(),
                        turn.taskId(),
                        turn.branchId(),
                        turn.userId(),
                        turn.accountId(),
                        turn.payloadHash(),
                        turn.baseReviewId(),
                        turn.revision(),
                        turn.message(),
                        DashboardTurn.Status.FAILED,
                        "INTERRUPTED",
                        null,
                        turn.leaseUntil(),
                        failed
                    )
                );
            });
        }
        jdbc.update("delete from ai_dashboard_tasks where retain_until<?", time(clock.instant()));
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot encode dashboard task state", failure);
        }
    }

    private <T> T read(String value, Class<T> type) {
        try {
            return mapper.readValue(value, type);
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot decode dashboard task state", failure);
        }
    }

    private Timestamp time(Instant value) {
        return Timestamp.from(value);
    }
}
