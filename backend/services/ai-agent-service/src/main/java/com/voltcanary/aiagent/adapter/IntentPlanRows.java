package com.voltcanary.aiagent.adapter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.conversation.ConversationMessageKind;
import com.voltcanary.aiagent.domain.ConversationRedaction;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.StoredPlanSchema;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Scope;
import com.voltcanary.common.business.failure.FailureKind;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;

/** Rows of a plan and its conversation, always read and written within the owner's boundary. */
@RequiredArgsConstructor
final class IntentPlanRows {

    private static final long CONVERSATION_REVISION_STEP = 1;
    private static final long ONE_CONVERSATION = 1;

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Clock clock;

    IntentPlans.State read(Scope owner, UUID id) {
        var states = jdbc.query(
            """
            select p.state_json,p.schema_version from ai_orchestrations p join ai_conversations c on c.id=p.conversation_id
            where p.id=? and p.user_id=? and p.account_id=? and c.user_id=? and c.account_id=? and c.expires_at>?
            """,
            (row, index) -> {
                StoredPlanSchema schema = StoredPlanSchema.fromVersion(row.getInt(2));
                var state = parse(row.getString(1), IntentPlans.State.class);
                if (
                    (schema == StoredPlanSchema.GRAPH_EXECUTION) != (state.execution() != null)
                ) throw IntentPlans.reject("PERSISTED_GRAPH_SCHEMA_MISMATCH");
                return state;
            },
            id,
            owner.userId(),
            owner.accountId(),
            owner.userId(),
            owner.accountId(),
            now()
        );
        if (states.isEmpty()) throw new IntentPlans.Rejected(
            FailureKind.NOT_FOUND,
            "PLAN_UNAVAILABLE"
        );
        return states.getFirst();
    }

    void requireNotExpired(IntentPlans.State state) {
        if (!state.expiresAt().isAfter(clock.instant())) throw new IntentPlans.Rejected(
            FailureKind.EXPIRED,
            "PLAN_EXPIRED"
        );
    }

    void write(Scope owner, IntentPlans.State state, UUID activeRequest) {
        jdbc.update(
            "update ai_orchestrations set revision=?,state_json=?,schema_version=?,active_request_id=?,updated_at=? where id=? and user_id=? and account_id=?",
            state.revision(),
            json(state),
            (state.execution() == null
                ? StoredPlanSchema.STATE_ONLY
                : StoredPlanSchema.GRAPH_EXECUTION
            ).version(),
            activeRequest,
            now(),
            state.planId(),
            owner.userId(),
            owner.accountId()
        );
    }

    UUID append(
        UUID conversation,
        UUID request,
        ConversationMessageKind kind,
        String text,
        UUID plan,
        String outcome
    ) {
        var existing = jdbc.query(
            "select id from ai_conversation_messages where conversation_id=? and request_id=? and kind=?",
            (row, index) -> row.getObject(1, UUID.class),
            conversation,
            request,
            kind.name()
        );
        if (!existing.isEmpty()) return existing.getFirst();
        UUID id = IntentPlans.stable(request, kind.name());
        Long sequence = jdbc.queryForObject(
            "select revision+? from ai_conversations where id=?",
            Long.class,
            CONVERSATION_REVISION_STEP,
            conversation
        );
        String safe = ConversationRedaction.text(text == null ? "" : text);
        jdbc.update(
            """
            insert into ai_conversation_messages(id,conversation_id,sequence,request_id,role,kind,display_text,redacted,plan_id,turn_id,outcome,created_at)
            values(?,?,?,?,?,?,?,?,?,?,?,?)
            """,
            id,
            conversation,
            sequence,
            request,
            kind.role().wireValue(),
            kind.name(),
            safe,
            ConversationRedaction.marked(text, safe),
            plan,
            request,
            outcome,
            now()
        );
        jdbc.update(
            "update ai_conversations set revision=?,updated_at=? where id=?",
            sequence,
            now(),
            conversation
        );
        return id;
    }

    void lockConversation(Scope owner, UUID conversation) {
        var rows = jdbc.query(
            "select id from ai_conversations where id=? and user_id=? and account_id=? and expires_at>? for update",
            (row, index) -> row.getObject(1, UUID.class),
            conversation,
            owner.userId(),
            owner.accountId(),
            now()
        );
        if (rows.isEmpty()) throw new IntentPlans.Rejected(
            FailureKind.NOT_FOUND,
            "CONVERSATION_UNAVAILABLE"
        );
    }

    void lockRead(Scope owner, UUID conversation) {
        Long count = jdbc.queryForObject(
            "select count(*) from ai_conversations where id=? and user_id=? and account_id=? and expires_at>?",
            Long.class,
            conversation,
            owner.userId(),
            owner.accountId(),
            now()
        );
        if (count == null || count != ONE_CONVERSATION) throw new IntentPlans.Rejected(
            FailureKind.NOT_FOUND,
            "CONVERSATION_UNAVAILABLE"
        );
    }

    Instant instant() {
        return clock.instant();
    }

    Timestamp now() {
        return time(clock.instant());
    }

    static Timestamp time(Instant instant) {
        return Timestamp.from(instant);
    }

    String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException invalid) {
            throw new IllegalStateException("ORCHESTRATION_ENCODING");
        }
    }

    <T> T parse(String json, Class<T> type) {
        try {
            return mapper.readValue(json, type);
        } catch (JsonProcessingException invalid) {
            throw new IllegalStateException("ORCHESTRATION_DECODING");
        }
    }
}
