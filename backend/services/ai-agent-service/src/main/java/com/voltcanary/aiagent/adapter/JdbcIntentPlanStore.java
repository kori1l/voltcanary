package com.voltcanary.aiagent.adapter;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.conflict;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.domain.ConversationMessageKind;
import com.voltcanary.aiagent.domain.ConversationMessageRole;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.orchestration.collaboration.CollaborationStore;
import com.voltcanary.aiagent.orchestration.collaboration.RequirementAnswers;
import com.voltcanary.aiagent.orchestration.collaboration.Requirements;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationRequestKind;
import com.voltcanary.aiagent.orchestration.plan.PlanQuestions;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Scope;
import com.voltcanary.aiagent.settings.ConversationProperties;
import com.voltcanary.common.business.failure.FailureKind;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Reuses the conversation journal and its owner/retention boundary. No remote calls in transactions. */
public class JdbcIntentPlanStore implements IntentPlanStore {

    private static final int LATEST_INPUT_ROWS = 1;
    private static final long COLLABORATION_REVISION_STEP = 1;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ProtocolValidator validator;
    private final JdbcCollaborationStore collaboration;
    private final PlanQuestions questions;
    private final IntentPlanRows rows;
    private final IntentPlanResourceEvents resources;
    private final IntentPlanTurnClaims claims;
    private final IntentPlanTurnCommits commits;
    private final IntentPlanRequirementCommits requirements;

    public JdbcIntentPlanStore(
        JdbcTemplate jdbc,
        TransactionTemplate tx,
        ObjectMapper mapper,
        ProtocolValidator validator,
        ConversationProperties properties
    ) {
        this(jdbc, tx, mapper, validator, Clock.systemUTC(), properties.getLease());
    }

    public JdbcIntentPlanStore(
        JdbcTemplate jdbc,
        TransactionTemplate tx,
        ObjectMapper mapper,
        ProtocolValidator validator,
        Clock clock,
        Duration lease
    ) {
        this(jdbc, tx, mapper, validator, clock, lease, null);
    }

    public JdbcIntentPlanStore(
        JdbcTemplate jdbc,
        TransactionTemplate tx,
        ObjectMapper mapper,
        ProtocolValidator validator,
        Clock clock,
        Duration lease,
        JdbcCollaborationStore collaboration
    ) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(tx.getTransactionManager());
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.validator = validator;
        this.questions = new PlanQuestions(validator);
        this.collaboration = collaboration;
        rows = new IntentPlanRows(jdbc, mapper, clock);
        resources = new IntentPlanResourceEvents(jdbc, rows);
        claims = new IntentPlanTurnClaims(jdbc, rows, validator, lease);
        commits = new IntentPlanTurnCommits(jdbc, rows, resources, mapper, validator);
        requirements = new IntentPlanRequirementCommits(jdbc, rows, claims, commits);
    }

    @Override
    public IntentPlans.Claim begin(
        Scope owner,
        IntentPlans.State seed,
        UUID request,
        long expected,
        OrchestrationRequestKind kind,
        String requestJson,
        String rawMessage,
        boolean interrupt
    ) {
        return begin(
            owner,
            seed,
            request,
            expected,
            kind,
            requestJson,
            rawMessage,
            interrupt,
            null
        );
    }

    @Override
    public IntentPlans.Claim begin(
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
        return tx.execute(transaction ->
            claims.claim(
                new IntentPlanTurnClaims.Turn(
                    owner,
                    seed,
                    request,
                    expected,
                    kind,
                    requestJson,
                    rawMessage,
                    interrupt,
                    conversationRevision
                )
            )
        );
    }

    @Override
    public IntentPlans.State read(Scope owner, UUID id) {
        return rows.read(owner, id);
    }

    @Override
    public UUID conversation(Scope owner, UUID id) {
        return rows.read(owner, id).conversationId();
    }

    @Override
    public IntentPlans.State commit(
        IntentPlans.Token token,
        IntentPlans.State state,
        String reply,
        boolean terminal
    ) {
        return tx.execute(transaction -> {
            if (terminal && collaboration != null) {
                commits.activate(token);
            }
            var updated =
                terminal && collaboration != null
                    ? arbitrateConsultationQuestion(token, state)
                    : state;
            if (terminal && collaboration != null && updated == state) {
                synchronizeRequirementQuestion(token, state);
            }
            return commits.commit(
                token,
                updated,
                updated == state ? reply : updated.pendingQuestion().question().text(),
                terminal
            );
        });
    }

    private IntentPlans.State arbitrateConsultationQuestion(
        IntentPlans.Token token,
        IntentPlans.State state
    ) {
        if (!PlanQuestions.canArbitrate(state)) {
            return state;
        }
        rows.lockConversation(token.owner(), token.conversationId());
        var snapshot = collaboration.readInTransaction(token.owner(), token.planId());
        var decision = questions.arbitrate(token, state, snapshot, rows.instant());
        if (decision == null) {
            return state;
        }
        collaboration.updateInTransaction(
            token,
            snapshot.revision(),
            "consultation-question:" + token.requestId(),
            SkillRegistry.digest(rows.json(decision.question())),
            (before, time) -> {
                if (!decision.question().expiresAt().isAfter(time)) {
                    throw conflict("QUESTION_EXPIRED");
                }
                return new CollaborationStore.State(
                    before.revision() + COLLABORATION_REVISION_STEP,
                    decision.requirements(),
                    before.consultations()
                );
            },
            (before, next) -> {}
        );
        return decision.plan();
    }

    private void synchronizeRequirementQuestion(IntentPlans.Token token, IntentPlans.State state) {
        rows.lockConversation(token.owner(), token.conversationId());
        var current = rows.read(token.owner(), token.planId());
        if (!PlanQuestions.shouldSynchronize(token, state, current)) {
            return;
        }
        var snapshot = collaboration.readInTransaction(token.owner(), token.planId());
        if (
            !PlanQuestions.supportsNameQuestion(state) && snapshot.requirements().question() == null
        ) {
            return;
        }
        collaboration.updateInTransaction(
            token,
            snapshot.revision(),
            "question:" + token.requestId(),
            SkillRegistry.digest(rows.json(state)),
            (before, now) -> questions.synchronize(token, state, before, now),
            (before, next) -> {}
        );
    }

    /** The caller supplies the affected step IDs from the reviewed requirement bindings. */
    public IntentPlans.State commitRequirements(
        JdbcCollaborationStore collaboration,
        IntentPlans.Token token,
        long expectedCollaboration,
        String requestKey,
        String digest,
        CollaborationStore.Mutation mutation,
        Set<String> affectedSteps,
        String reply
    ) {
        var change = new IntentPlanRequirementCommits.Change(
            requestKey,
            digest,
            mutation,
            affectedSteps,
            reply
        );
        return tx.execute(transaction ->
            requirements.commit(
                collaboration,
                token,
                expectedCollaboration,
                change,
                OrchestrationRequestKind.TURN
            )
        );
    }

    @Override
    public IntentPlans.State submitRequirementAnswer(
        RequirementAnswers answers,
        Scope owner,
        UUID planId,
        JsonNode body
    ) {
        return submitRequirementAnswer(collaboration, answers, owner, planId, body);
    }

    public IntentPlans.State submitRequirementAnswer(
        JdbcCollaborationStore collaboration,
        RequirementAnswers answers,
        Scope owner,
        UUID planId,
        JsonNode body
    ) {
        validator.validate("collab.RequirementsAnswer", body);
        if (!planId.toString().equals(body.get("planId").textValue())) {
            throw Requirements.invalid("REQUIREMENT_PLAN_CHANGED");
        }
        UUID request = UUID.fromString(body.get("requestId").textValue());
        var answer = body.get("answer");
        String display = answer.get("kind").textValue().equals("TEXT")
            ? answer.get("text").textValue()
            : AssistantMessages.CLARIFICATION_ANSWER.text();
        return tx.execute(transaction ->
            requirements.answer(collaboration, answers, owner, planId, request, body, display)
        );
    }

    @Override
    public Set<String> sourceMessages(Scope owner, UUID conversation) {
        rows.lockRead(owner, conversation);
        return Set.copyOf(
            jdbc.query(
                "select id from ai_conversation_messages where conversation_id=? and kind=? and role=?",
                (row, index) -> row.getObject(1, UUID.class).toString(),
                conversation,
                ConversationMessageKind.INPUT.name(),
                ConversationMessageRole.USER.wireValue()
            )
        );
    }

    @Override
    public List<IntentPlans.ResourceEvent> resources(
        Scope owner,
        UUID conversation,
        long after,
        int limit
    ) {
        return resources.page(owner, conversation, after, limit);
    }

    @Override
    public IntentPlans.SourceMessage latestInput(Scope owner, UUID plan) {
        var state = rows.read(owner, plan);
        var messages = jdbc.query(
            "select id,display_text from ai_conversation_messages where conversation_id=? and plan_id=? and kind=? and role=? order by sequence desc limit ?",
            (row, index) ->
                new IntentPlans.SourceMessage(row.getObject(1, UUID.class), row.getString(2)),
            state.conversationId(),
            plan,
            ConversationMessageKind.INPUT.name(),
            ConversationMessageRole.USER.wireValue(),
            LATEST_INPUT_ROWS
        );
        if (messages.isEmpty()) {
            throw IntentPlans.reject("SOURCE_MESSAGE_UNAVAILABLE");
        }
        return messages.getFirst();
    }

    @Override
    public String request(Scope owner, UUID plan, UUID request) {
        rows.read(owner, plan);
        var requests = jdbc.query(
            "select r.request_json,r.request_kind,m.display_text from ai_orchestration_requests r join ai_conversation_messages m on m.id=r.message_id where r.plan_id=? and r.request_id=?",
            (row, index) -> {
                var document = validator.parse(row.getString(1));
                if (
                    OrchestrationRequestKind.fromStored(row.getString(2)) ==
                    OrchestrationRequestKind.TURN
                ) {
                    ((ObjectNode) document).put("message", row.getString(3));
                }
                return document.toString();
            },
            plan,
            request
        );
        if (requests.isEmpty()) {
            throw new IntentPlans.Rejected(FailureKind.NOT_FOUND, "TURN_UNAVAILABLE");
        }
        return requests.getFirst();
    }

    public static UUID stable(UUID request, String kind) {
        return IntentPlans.stable(request, kind);
    }
}
