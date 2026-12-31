package com.voltcanary.aiagent.adapter;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.conflict;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.domain.ConversationMessageKind;
import com.voltcanary.aiagent.domain.ConversationMessageRole;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.collaboration.CollaborationStore;
import com.voltcanary.aiagent.orchestration.collaboration.RequirementAnswers;
import com.voltcanary.aiagent.orchestration.collaboration.Requirements;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.PendingQuestion;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationRequestKind;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationRequestStatus;
import com.voltcanary.aiagent.orchestration.plan.RequirementPlanEdits;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Scope;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;

/** Changes requirements and the plan steps bound to them together; the caller owns the transaction. */
@RequiredArgsConstructor
final class IntentPlanRequirementCommits {

    private static final int MAX_COLLABORATION_REQUEST_KEY_CHARACTERS = 147;
    private static final long COLLABORATION_REVISION_STEP = 1;
    private static final int EXPECTED_CHANGED_ROWS = 1;

    private final JdbcTemplate jdbc;
    private final IntentPlanRows rows;
    private final IntentPlanTurnClaims claims;
    private final IntentPlanTurnCommits commits;

    /** The affected steps come from the reviewed requirement bindings. */
    record Change(
        String requestKey,
        String digest,
        CollaborationStore.Mutation mutation,
        Set<String> affectedSteps,
        String reply
    ) {
        Change {
            affectedSteps = Set.copyOf(affectedSteps);
            if (
                requestKey == null ||
                requestKey.isBlank() ||
                requestKey.length() > MAX_COLLABORATION_REQUEST_KEY_CHARACTERS ||
                digest == null ||
                !digest.matches("[0-9a-f]{64}")
            ) {
                throw Requirements.invalid("INVALID_COLLABORATION_REQUEST");
            }
        }

        String key() {
            return "requirements:" + requestKey;
        }
    }

    private record RequirementInput(String digest, String questionJson) {}

    IntentPlans.State answer(
        JdbcCollaborationStore collaboration,
        RequirementAnswers answers,
        Scope owner,
        UUID planId,
        UUID request,
        JsonNode body,
        String display
    ) {
        var current = rows.read(owner, planId);
        rows.lockConversation(owner, current.conversationId());
        current = rows.read(owner, planId);
        rows.requireNotExpired(current);
        var claim = claims.claim(
            new IntentPlanTurnClaims.Turn(
                owner,
                current,
                request,
                current.revision(),
                OrchestrationRequestKind.REQUIREMENTS_ANSWER,
                rows.json(body),
                display,
                false,
                null
            )
        );
        if (!claim.claimed()) {
            if (claim.requestStatus() != OrchestrationRequestStatus.COMPLETED) {
                throw conflict("REQUIREMENT_ANSWER_NOT_COMPLETED");
            }
            return claim.state();
        }
        var snapshot = collaboration.readInTransaction(owner, planId);
        return commitAnswer(collaboration, answers, claim.token(), snapshot.revision(), body);
    }

    private IntentPlans.State commitAnswer(
        JdbcCollaborationStore collaboration,
        RequirementAnswers answers,
        IntentPlans.Token token,
        long expectedCollaboration,
        JsonNode body
    ) {
        OrchestrationRequestKind kind = OrchestrationRequestKind.REQUIREMENTS_ANSWER;
        String inputDigest = SkillRegistry.digest(kind.name() + ":" + rows.json(body));
        return commit(
            collaboration,
            token,
            expectedCollaboration,
            new Change(
                token.requestId().toString(),
                inputDigest,
                (before, now) -> {
                    requireAnsweredQuestion(token, inputDigest);
                    return new CollaborationStore.State(
                        before.revision() + COLLABORATION_REVISION_STEP,
                        answers.apply(before.requirements(), body, token, now),
                        before.consultations()
                    );
                },
                Set.of(),
                AssistantMessages.CLARIFICATION_ANSWER_SAVED.text()
            ),
            kind
        );
    }

    private void requireAnsweredQuestion(IntentPlans.Token token, String inputDigest) {
        var input = jdbc.queryForObject(
            """
            select r.payload_digest,r.answered_question_json from ai_orchestration_requests r
            join ai_conversation_messages m on m.id=r.message_id and m.request_id=r.request_id
                and m.plan_id=r.plan_id and m.conversation_id=r.conversation_id
            where r.plan_id=? and r.request_id=? and m.id=? and m.role=? and m.kind=?
            """,
            (row, index) -> new RequirementInput(row.getString(1), row.getString(2)),
            token.planId(),
            token.requestId(),
            token.messageId(),
            ConversationMessageRole.USER.wireValue(),
            ConversationMessageKind.INPUT.name()
        );
        if (input == null || !inputDigest.equals(input.digest())) {
            throw conflict("REQUIREMENT_ANSWER_INPUT_CHANGED");
        }
        if (
            input.questionJson() == null ||
            !Objects.equals(
                token.answeredQuestion(),
                rows.parse(input.questionJson(), PendingQuestion.class)
            )
        ) {
            throw conflict("QUESTION_CHANGED");
        }
    }

    IntentPlans.State commit(
        JdbcCollaborationStore collaboration,
        IntentPlans.Token token,
        long expectedCollaboration,
        Change change,
        OrchestrationRequestKind kind
    ) {
        String key = change.key();
        String boundDigest = boundDigest(token, expectedCollaboration, change);
        rows.lockConversation(token.owner(), token.conversationId());
        var current = rows.read(token.owner(), token.planId());
        if (!current.conversationId().equals(token.conversationId())) {
            throw conflict("REQUIREMENT_PLAN_CHANGED");
        }
        var completed = completedDigests(token, key);
        if (!completed.isEmpty()) {
            if (!boundDigest.equals(completed.getFirst())) {
                throw conflict("COLLABORATION_REQUEST_KEY_CONFLICT");
            }
            rows.requireNotExpired(current);
            return current;
        }
        var kinds = jdbc.query(
            "select request_kind from ai_orchestration_requests where plan_id=? and request_id=?",
            (row, index) -> OrchestrationRequestKind.fromStored(row.getString(1)),
            token.planId(),
            token.requestId()
        );
        if (!kinds.equals(List.of(kind))) {
            throw conflict("REQUIREMENT_TURN_REQUIRED");
        }
        collaboration.updateInTransaction(
            token,
            expectedCollaboration,
            key,
            boundDigest,
            change.mutation(),
            (before, next) -> {
                var edit = RequirementPlanEdits.apply(
                    token,
                    current,
                    before,
                    next,
                    change.affectedSteps(),
                    kind
                );
                edit.invalidatedReviews().forEach(review -> invalidatePendingReview(token, review));
                var question = next.requirements().question();
                commits.commit(
                    token,
                    edit.state(),
                    question == null ? change.reply() : question.text(),
                    true
                );
            }
        );
        return rows.read(token.owner(), token.planId());
    }

    private void invalidatePendingReview(IntentPlans.Token token, UUID review) {
        int updated = jdbc.update(
            """
            update ai_reviewed_plans set status=?,updated_at=?
            where id=? and user_id=? and account_id=? and status=?
            """,
            ReviewedPlanStatus.SUPERSEDED.name(),
            rows.now(),
            review,
            token.owner().userId(),
            token.owner().accountId(),
            ReviewedPlanStatus.READY.name()
        );
        if (updated != EXPECTED_CHANGED_ROWS) {
            throw conflict("REQUIREMENT_REVIEW_NOT_READY");
        }
    }

    private String boundDigest(IntentPlans.Token token, long expectedCollaboration, Change change) {
        return SkillRegistry.digest(
            rows.json(
                List.of(
                    token.requestId(),
                    change.digest(),
                    expectedCollaboration,
                    change.affectedSteps().stream().sorted().toList(),
                    Objects.requireNonNullElse(change.reply(), "")
                )
            )
        );
    }

    private List<String> completedDigests(IntentPlans.Token token, String key) {
        return jdbc.query(
            """
            select e.request_digest from ai_orchestration_collaboration_events e
            join ai_orchestration_requests r on r.plan_id=e.plan_id and r.request_id=e.turn_id
            where e.plan_id=? and e.request_key=? and r.request_id=? and r.message_id=? and r.status=?
            """,
            (row, index) -> row.getString(1),
            token.planId(),
            key,
            token.requestId(),
            token.messageId(),
            OrchestrationRequestStatus.COMPLETED.name()
        );
    }
}
