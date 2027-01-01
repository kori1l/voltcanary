package com.voltcanary.aiagent.adapter;

import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Scope;
import com.voltcanary.common.business.failure.FailureKind;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;

/** Resources a conversation has created, in the order in which their receipts were confirmed. */
@RequiredArgsConstructor
final class IntentPlanResourceEvents {

    private static final int MAX_RESOURCE_PAGE_SIZE = 100;
    private static final int MIN_RESOURCE_PAGE_SIZE = 1;
    private static final long BEFORE_FIRST_RESOURCE_SEQUENCE = 0;
    private static final long RESOURCE_SEQUENCE_STEP = 1;

    private final JdbcTemplate jdbc;
    private final IntentPlanRows rows;

    /** The caller holds the conversation lock, so no other turn takes a sequence number meanwhile. */
    void record(IntentPlans.Token token, IntentPlans.State current, IntentPlans.State next) {
        var known = new HashSet<String>();
        current.facts().forEach(fact -> known.add(fact.fact().factId()));
        if (
            next
                .facts()
                .stream()
                .allMatch(fact -> fact.output() == null || known.contains(fact.fact().factId()))
        ) {
            return;
        }
        long sequence = jdbc
            .query(
                "select sequence,fact_id from ai_orchestration_resource_events where conversation_id=?",
                (row, index) -> {
                    known.add(row.getString(2));
                    return row.getLong(1);
                },
                token.conversationId()
            )
            .stream()
            .mapToLong(Long::longValue)
            .max()
            .orElse(BEFORE_FIRST_RESOURCE_SEQUENCE);
        var events = new ArrayList<Object[]>();
        var reviews = new LinkedHashSet<UUID>();
        for (var confirmed : next.facts()) {
            var output = confirmed.output();
            if (output == null || !known.add(confirmed.fact().factId())) {
                continue;
            }
            var step = next
                .steps()
                .stream()
                .filter(item -> output.reviewId().toString().equals(item.reviewId()))
                .findFirst()
                .orElseThrow(() -> IntentPlans.reject("FACT_STEP_UNAVAILABLE"));
            sequence += RESOURCE_SEQUENCE_STEP;
            events.add(new Object[] {
                token.conversationId(),
                sequence,
                UUID.fromString(confirmed.fact().sourceMessageId()),
                step.stepId(),
                step.intentId(),
                confirmed.fact().factId(),
                output.reviewId(),
                output.actionId(),
                output.key(),
                output.type(),
                output.pointer(),
                output.resourceKind() == null ? null : output.resourceKind().wireValue(),
            });
            reviews.add(output.reviewId());
        }
        jdbc.batchUpdate(
            """
            insert into ai_orchestration_resource_events(conversation_id,sequence,source_message_id,step_id,intent_id,fact_id,review_id,action_id,output_key,output_type,output_pointer,resource_kind)
            values(?,?,?,?,?,?,?,?,?,?,?,?)
            """,
            events
        );
        // A longer conversation retention must not leave live resource links pointing at purged receipts.
        jdbc.batchUpdate(
            """
            update ai_reviewed_plans set retain_until=case
            when retain_until<(select expires_at from ai_conversations where id=?)
            then (select expires_at from ai_conversations where id=?) else retain_until end
            where id=? and user_id=? and account_id=?
            """,
            reviews
                .stream()
                .map(review -> new Object[] {
                    token.conversationId(),
                    token.conversationId(),
                    review,
                    token.owner().userId(),
                    token.owner().accountId(),
                })
                .toList()
        );
    }

    List<IntentPlans.ResourceEvent> page(Scope owner, UUID conversation, long after, int limit) {
        rows.lockRead(owner, conversation);
        if (
            after < BEFORE_FIRST_RESOURCE_SEQUENCE ||
            limit < MIN_RESOURCE_PAGE_SIZE ||
            limit > MAX_RESOURCE_PAGE_SIZE
        ) {
            throw new IntentPlans.Rejected(FailureKind.INVALID_REQUEST, "INVALID_PAGE");
        }
        return jdbc.query(
            "select * from ai_orchestration_resource_events where conversation_id=? and sequence>? order by sequence limit ?",
            (row, index) ->
                new IntentPlans.ResourceEvent(
                    row.getLong("sequence"),
                    row.getObject("source_message_id", UUID.class),
                    row.getString("step_id"),
                    row.getString("intent_id"),
                    row.getString("fact_id"),
                    new IntentPlans.Output(
                        row.getString("output_key"),
                        row.getString("output_type"),
                        row.getObject("review_id", UUID.class),
                        row.getObject("action_id", UUID.class),
                        row.getString("output_pointer"),
                        row.getString("resource_kind") == null
                            ? null
                            : PlanningResourceKind.fromWire(row.getString("resource_kind"))
                    )
                ),
            conversation,
            after,
            limit
        );
    }
}
