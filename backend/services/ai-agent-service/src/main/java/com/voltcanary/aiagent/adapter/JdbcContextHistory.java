package com.voltcanary.aiagent.adapter;

import com.voltcanary.aiagent.domain.ConversationMessageKind;
import com.voltcanary.aiagent.domain.ConversationMessageRole;
import com.voltcanary.aiagent.orchestration.context.ContextSources;
import com.voltcanary.aiagent.orchestration.context.DialogueProjectionLimits;
import com.voltcanary.aiagent.orchestration.context.HistoryPagePolicy;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.DialogueMessagesItem;
import com.voltcanary.aiagent.orchestration.contract.DialogueMessageKind;
import com.voltcanary.aiagent.orchestration.contract.DialogueMessageRole;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts.Session;
import com.voltcanary.common.business.failure.FailureKind;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;

/** Bounded reads from the existing transcript; no reconciliation, summarization or second history store. */
@RequiredArgsConstructor
public final class JdbcContextHistory implements ContextSources.History {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    private void check(Session session, UUID conversation) {
        Long count = jdbc.queryForObject(
            "select count(*) from ai_conversations where id=? and user_id=? and account_id=? and expires_at>?",
            Long.class,
            conversation,
            session.owner().userId(),
            session.owner().accountId(),
            Timestamp.from(clock.instant())
        );
        if (count == null || count != 1) {
            throw new IntentPlans.Rejected(FailureKind.NOT_FOUND, "CONVERSATION_UNAVAILABLE");
        }
    }

    @Override
    public long through(Session session, UUID conversation) {
        check(session, conversation);
        return jdbc.queryForObject(
            "select coalesce(max(sequence),0) from ai_conversation_messages where conversation_id=?",
            Long.class,
            conversation
        );
    }

    @Override
    public long count(Session session, UUID conversation, long through) {
        check(session, conversation);
        return jdbc.queryForObject(
            "select count(*) from ai_conversation_messages where conversation_id=? and sequence<=?",
            Long.class,
            conversation,
            through
        );
    }

    @Override
    public List<DialogueMessagesItem> required(
        Session session,
        UUID conversation,
        long through,
        Set<String> ids
    ) {
        check(session, conversation);
        if (ids.isEmpty()) {
            return List.of();
        }
        if (ids.size() > DialogueProjectionLimits.MAX_MANDATORY_MESSAGES) {
            throw IntentPlans.reject("MANDATORY_DIALOGUE_REQUIRES_NARROWING");
        }
        var args = new ArrayList<Object>(List.of(conversation, through));
        ids.forEach(id -> args.add(UUID.fromString(id)));
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        var rows = jdbc.query(
            "select * from ai_conversation_messages where conversation_id=? and sequence<=? and id in (" +
                placeholders +
                ") order by sequence",
            (row, index) -> message(row),
            args.toArray()
        );
        if (rows.size() != ids.size()) {
            throw IntentPlans.reject("MANDATORY_DIALOGUE_UNAVAILABLE");
        }
        return rows;
    }

    @Override
    public List<DialogueMessagesItem> recent(
        Session session,
        UUID conversation,
        long through,
        int limit
    ) {
        check(session, conversation);
        if (
            limit < HistoryPagePolicy.MIN_MESSAGES ||
            limit > DialogueProjectionLimits.MESSAGE_CANDIDATES
        ) {
            throw IntentPlans.reject("HISTORY_PAGE_LIMIT");
        }
        return jdbc.query(
            "select * from ai_conversation_messages where conversation_id=? and sequence<=? order by sequence desc limit ?",
            (row, index) -> message(row),
            conversation,
            through,
            limit
        );
    }

    @Override
    public List<DialogueMessagesItem> page(
        Session session,
        UUID conversation,
        long through,
        long after,
        int limit
    ) {
        check(session, conversation);
        limit(limit);
        return jdbc.query(
            "select * from ai_conversation_messages where conversation_id=? and sequence>? and sequence<=? order by sequence limit ?",
            (row, index) -> message(row),
            conversation,
            after,
            through,
            limit
        );
    }

    private static void limit(int limit) {
        if (limit < HistoryPagePolicy.MIN_MESSAGES || limit > HistoryPagePolicy.MAX_DATABASE_ROWS) {
            throw IntentPlans.reject("HISTORY_PAGE_LIMIT");
        }
    }

    private DialogueMessagesItem message(ResultSet row) throws SQLException {
        ConversationMessageKind storedKind;
        ConversationMessageRole storedRole;
        try {
            storedKind = ConversationMessageKind.fromStored(row.getString("kind"));
            storedRole = ConversationMessageRole.fromWire(row.getString("role"));
        } catch (IllegalStateException | IllegalArgumentException invalid) {
            throw IntentPlans.reject("CONTEXT_HISTORY_KIND_UNSUPPORTED");
        }
        if (storedKind.role() != storedRole) {
            throw IntentPlans.reject("CONTEXT_HISTORY_KIND_UNSUPPORTED");
        }
        DialogueMessageKind kind = switch (storedKind) {
            case EXECUTION -> DialogueMessageKind.EXECUTION_RESULT;
            case CONFIRMATION, CONTROL, INPUT -> DialogueMessageKind.INPUT;
            case REPLY -> DialogueMessageKind.REPLY;
        };
        DialogueMessageRole role = switch (storedRole) {
            case USER -> DialogueMessageRole.USER;
            case ASSISTANT -> DialogueMessageRole.ASSISTANT;
        };
        return new DialogueMessagesItem(
            row.getObject("id", UUID.class).toString(),
            row.getLong("sequence"),
            role,
            kind,
            row.getString("display_text"),
            null,
            null,
            null
        );
    }
}
