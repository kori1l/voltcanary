package com.voltcanary.aiagent.adapter;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.conflict;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.conversation.ConversationRequestStatus;
import com.voltcanary.aiagent.domain.ConversationMessageKind;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationRequestStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;

/** Stores the result of a turn that still owns its plan; the caller owns the transaction. */
@RequiredArgsConstructor
final class IntentPlanTurnCommits {

    private static final long PLAN_REVISION_STEP = 1;

    private final JdbcTemplate jdbc;
    private final IntentPlanRows rows;
    private final IntentPlanResourceEvents resources;
    private final ObjectMapper mapper;
    private final ProtocolValidator validator;

    /** Another parallel confirmation may have written last; questions belong to the finishing one. */
    void activate(IntentPlans.Token token) {
        rows.lockConversation(token.owner(), token.conversationId());
        jdbc.update(
            "update ai_orchestrations set active_request_id=? where id=? and revision=?",
            token.requestId(),
            token.planId(),
            token.revision()
        );
    }

    IntentPlans.State commit(
        IntentPlans.Token token,
        IntentPlans.State state,
        String reply,
        boolean terminal
    ) {
        rows.lockConversation(token.owner(), token.conversationId());
        var current = rows.read(token.owner(), token.planId());
        requireOwned(token, current, state);
        var next = state.revision(current.revision() + PLAN_REVISION_STEP);
        if (next.wire() != null) {
            validator.validate("planState", mapper.valueToTree(next.wire()));
        }
        rows.write(token.owner(), next, terminal ? null : token.requestId());
        supersedeReplacedReviews(token, current, next);
        resources.record(token, current, next);
        if (terminal) {
            complete(token, next, reply);
        }
        return next;
    }

    private void requireOwned(
        IntentPlans.Token token,
        IntentPlans.State current,
        IntentPlans.State state
    ) {
        if (
            current.revision() != token.revision() ||
            !state.planId().equals(current.planId()) ||
            !state.conversationId().equals(current.conversationId())
        ) {
            throw conflict(IntentPlanStore.STALE_REVISION);
        }
        if (
            current.execution() != null &&
            (state.execution() == null ||
                !current.execution().engine().equals(state.execution().engine()) ||
                !current.execution().definition().equals(state.execution().definition()))
        ) {
            throw conflict("GRAPH_ENGINE_VERSION_CHANGED");
        }
        var pending = jdbc.query(
            """
            select r.status from ai_orchestration_requests r join ai_conversation_requests c
            on c.conversation_id=r.conversation_id and c.request_id=r.request_id
            where r.plan_id=? and r.request_id=? and r.status=? and c.status=? and r.lease_until>?
            """,
            (row, index) -> OrchestrationRequestStatus.fromStored(row.getString(1)),
            token.planId(),
            token.requestId(),
            OrchestrationRequestStatus.PENDING.name(),
            ConversationRequestStatus.PENDING.name(),
            rows.now()
        );
        if (pending.isEmpty()) {
            throw conflict("TURN_NO_LONGER_OWNED");
        }
    }

    private void supersedeReplacedReviews(
        IntentPlans.Token token,
        IntentPlans.State current,
        IntentPlans.State next
    ) {
        for (var entry : current.reviews().entrySet()) {
            var replacement = next.reviews().get(entry.getKey());
            if (
                replacement != null && !replacement.reviewId().equals(entry.getValue().reviewId())
            ) {
                jdbc.update(
                    "update ai_reviewed_plans set status=? where id=? and user_id=? and account_id=? and status=?",
                    ReviewedPlanStatus.SUPERSEDED.name(),
                    entry.getValue().reviewId(),
                    token.owner().userId(),
                    token.owner().accountId(),
                    ReviewedPlanStatus.READY.name()
                );
            }
        }
    }

    private void complete(IntentPlans.Token token, IntentPlans.State next, String reply) {
        jdbc.update(
            "update ai_orchestration_requests set status=? where plan_id=? and request_id=?",
            OrchestrationRequestStatus.COMPLETED.name(),
            token.planId(),
            token.requestId()
        );
        jdbc.update(
            "update ai_conversation_requests set status=? where conversation_id=? and request_id=?",
            ConversationRequestStatus.COMPLETED.name(),
            token.conversationId(),
            token.requestId()
        );
        rows.append(
            token.conversationId(),
            token.requestId(),
            ConversationMessageKind.REPLY,
            reply,
            token.planId(),
            next.status().name()
        );
    }
}
