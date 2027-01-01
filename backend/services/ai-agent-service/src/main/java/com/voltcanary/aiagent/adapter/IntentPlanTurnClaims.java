package com.voltcanary.aiagent.adapter;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.conflict;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.conversation.ConversationRequestStatus;
import com.voltcanary.aiagent.domain.ConversationMessageKind;
import com.voltcanary.aiagent.domain.ConversationRedaction;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationRequestKind;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationRequestStatus;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Scope;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;

/** Claims a plan for one request; the caller owns the transaction. */
@RequiredArgsConstructor
final class IntentPlanTurnClaims {

    private static final int MAX_TITLE_CHARACTERS = 64;
    private static final long PLAN_REVISION_STEP = 1;

    private final JdbcTemplate jdbc;
    private final IntentPlanRows rows;
    private final ProtocolValidator validator;
    private final Duration lease;

    /** One submitted request; the conversation revision is null when the client did not send one. */
    record Turn(
        Scope owner,
        IntentPlans.State seed,
        UUID request,
        long expected,
        OrchestrationRequestKind kind,
        String requestJson,
        String rawMessage,
        boolean interrupt,
        Long conversationRevision
    ) {
        String digest() {
            return SkillRegistry.digest(kind.name() + ":" + requestJson);
        }
    }

    private record Pending(UUID id, Instant until, OrchestrationRequestKind kind) {
        /** Each confirmation owns one reviewed step, so independent steps may execute together. */
        boolean parallelTo(OrchestrationRequestKind claimed, Instant now) {
            return (
                claimed == OrchestrationRequestKind.CONFIRMATION &&
                kind == OrchestrationRequestKind.CONFIRMATION &&
                until.isAfter(now)
            );
        }
    }

    IntentPlans.Claim claim(Turn turn) {
        rows.lockConversation(turn.owner(), turn.seed().conversationId());
        var prior = priorStatus(turn);
        if (prior != null) {
            return new IntentPlans.Claim(
                null,
                rows.read(turn.owner(), turn.seed().planId()),
                false,
                prior
            );
        }
        requireConversationRevision(turn);
        var state = lockedState(turn);
        if (state.revision() != turn.expected()) {
            throw conflict(IntentPlanStore.REVISION_CHANGED);
        }
        rows.requireNotExpired(state);
        releasePendingTurns(turn, state);
        return record(turn, state);
    }

    private OrchestrationRequestStatus priorStatus(Turn turn) {
        String digest = turn.digest();
        var prior = jdbc.query(
            "select plan_id,payload_digest,status from ai_orchestration_requests where conversation_id=? and request_id=?",
            (row, index) -> {
                if (
                    !digest.equals(row.getString("payload_digest")) ||
                    !turn.seed().planId().equals(row.getObject("plan_id", UUID.class))
                ) {
                    throw conflict("REQUEST_ID_CONFLICT");
                }
                return OrchestrationRequestStatus.fromStored(row.getString("status"));
            },
            turn.seed().conversationId(),
            turn.request()
        );
        return prior.isEmpty() ? null : prior.getFirst();
    }

    private void requireConversationRevision(Turn turn) {
        if (
            turn.conversationRevision() != null &&
            !turn
                .conversationRevision()
                .equals(
                    jdbc.queryForObject(
                        "select revision from ai_conversations where id=?",
                        Long.class,
                        turn.seed().conversationId()
                    )
                )
        ) {
            throw conflict("CONVERSATION_REVISION_CHANGED");
        }
    }

    /** Creates the plan with its first turn. */
    private IntentPlans.State lockedState(Turn turn) {
        var stored = jdbc.query(
            "select state_json from ai_orchestrations where id=? for update",
            (row, index) -> row.getString(1),
            turn.seed().planId()
        );
        if (stored.isEmpty()) {
            if (
                turn.expected() != IntentPlans.INITIAL_REVISION ||
                turn.kind() != OrchestrationRequestKind.TURN
            ) {
                throw conflict("PLAN_NOT_CREATED");
            }
            if (
                !turn.seed().steps().isEmpty() ||
                !turn.seed().facts().isEmpty() ||
                !turn.seed().reviews().isEmpty()
            ) {
                throw conflict("INVALID_PLAN_SEED");
            }
            jdbc.update(
                "insert into ai_orchestrations(id,conversation_id,user_id,account_id,revision,state_json,expires_at,updated_at) values(?,?,?,?,?,?,?,?)",
                turn.seed().planId(),
                turn.seed().conversationId(),
                turn.owner().userId(),
                turn.owner().accountId(),
                IntentPlans.INITIAL_REVISION,
                rows.json(turn.seed()),
                rows.time(turn.seed().expiresAt()),
                rows.now()
            );
            return turn.seed();
        }
        return rows.read(turn.owner(), turn.seed().planId());
    }

    private void releasePendingTurns(Turn turn, IntentPlans.State state) {
        var pending = jdbc.query(
            "select request_id,lease_until,request_kind from ai_orchestration_requests where plan_id=? and status=?",
            (row, index) ->
                new Pending(
                    row.getObject(1, UUID.class),
                    row.getTimestamp(2).toInstant(),
                    OrchestrationRequestKind.fromStored(row.getString(3))
                ),
            turn.seed().planId(),
            OrchestrationRequestStatus.PENDING.name()
        );
        var parallel = new HashSet<UUID>();
        for (var item : pending) {
            if (item.parallelTo(turn.kind(), rows.instant())) {
                parallel.add(item.id());
                continue;
            }
            if (!turn.interrupt() && item.until().isAfter(rows.instant())) {
                throw conflict("TURN_IN_PROGRESS");
            }
            jdbc.update(
                "update ai_orchestration_requests set status=? where plan_id=? and request_id=?",
                OrchestrationRequestStatus.UNKNOWN.name(),
                turn.seed().planId(),
                item.id()
            );
            jdbc.update(
                "update ai_conversation_requests set status=? where conversation_id=? and request_id=?",
                ConversationRequestStatus.UNKNOWN.name(),
                state.conversationId(),
                item.id()
            );
            rows.append(
                state.conversationId(),
                item.id(),
                ConversationMessageKind.REPLY,
                AssistantMessages.INTERRUPTED_REQUEST_SAVED_NO_AUTOMATIC_RETRY_WAS_PERFORMED.text(),
                turn.seed().planId(),
                OrchestrationRequestStatus.UNKNOWN.name()
            );
        }
        var busy = jdbc.query(
            "select request_id from ai_conversation_requests where conversation_id=? and status=?",
            (row, index) -> row.getObject(1, UUID.class),
            state.conversationId(),
            ConversationRequestStatus.PENDING.name()
        );
        if (!parallel.containsAll(busy)) {
            throw conflict("CONVERSATION_BUSY");
        }
    }

    private IntentPlans.Claim record(Turn turn, IntentPlans.State state) {
        var deadline = rows.instant().plus(lease);
        jdbc.update(
            "insert into ai_conversation_requests(conversation_id,request_id,payload_hash,status,plan_id,lease_until) values(?,?,?,?,?,?)",
            state.conversationId(),
            turn.request(),
            turn.digest(),
            ConversationRequestStatus.PENDING.name(),
            turn.seed().planId(),
            rows.time(deadline)
        );
        UUID message = rows.append(
            state.conversationId(),
            turn.request(),
            turn.kind().messageKind(),
            turn.rawMessage(),
            turn.seed().planId(),
            OrchestrationRequestStatus.PENDING.name()
        );
        if (turn.kind() == OrchestrationRequestKind.TURN) {
            rename(turn, state);
        }
        UUID primary = IntentPlans.stable(turn.request(), "primary");
        UUID replan = IntentPlans.stable(turn.request(), "replan");
        jdbc.update(
            """
            insert into ai_orchestration_requests(conversation_id,request_id,plan_id,request_kind,payload_digest,request_json,
            message_id,primary_call_id,replan_call_id,status,lease_until,answered_question_json) values(?,?,?,?,?,?,?,?,?,?,?,?)
            """,
            state.conversationId(),
            turn.request(),
            state.planId(),
            turn.kind().name(),
            turn.digest(),
            withoutRawText(turn),
            message,
            primary,
            replan,
            OrchestrationRequestStatus.PENDING.name(),
            rows.time(deadline),
            state.pendingQuestion() == null ? null : rows.json(state.pendingQuestion())
        );
        var claimed = state.revision(state.revision() + PLAN_REVISION_STEP);
        if (turn.conversationRevision() != null) {
            jdbc.update(
                "update ai_orchestration_requests set client_revision=? where plan_id=? and request_id=?",
                turn.conversationRevision(),
                state.planId(),
                turn.request()
            );
        }
        rows.write(turn.owner(), claimed, turn.request());
        return new IntentPlans.Claim(
            new IntentPlans.Token(
                turn.owner(),
                state.conversationId(),
                state.planId(),
                turn.request(),
                message,
                claimed.revision(),
                primary,
                replan,
                turn.rawMessage(),
                state.pendingQuestion()
            ),
            claimed,
            true,
            OrchestrationRequestStatus.PENDING
        );
    }

    private void rename(Turn turn, IntentPlans.State state) {
        String title = ConversationRedaction.text(turn.rawMessage())
            .replaceAll("\\s+", " ")
            .strip();
        if (title.length() > MAX_TITLE_CHARACTERS) {
            title = title.substring(0, MAX_TITLE_CHARACTERS);
        }
        jdbc.update(
            "update ai_conversations set title=? where id=? and not exists (select 1 from ai_conversation_messages where conversation_id=? and kind=? and request_id<>?)",
            title,
            state.conversationId(),
            state.conversationId(),
            ConversationMessageKind.INPUT.name(),
            turn.request()
        );
    }

    /** The conversation message keeps the redacted text; the request keeps everything else. */
    private String withoutRawText(Turn turn) {
        var metadata = validator.parse(turn.requestJson()).deepCopy();
        if (turn.kind() == OrchestrationRequestKind.TURN) {
            ((ObjectNode) metadata).remove("message");
        }
        if (turn.kind() == OrchestrationRequestKind.REQUIREMENTS_ANSWER) {
            ((ObjectNode) metadata).remove("answer");
        }
        return metadata.toString();
    }
}
