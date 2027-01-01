package com.voltcanary.aiagent.conversation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.conversation.ConversationContracts.Conversation;
import com.voltcanary.aiagent.conversation.ConversationContracts.Message;
import com.voltcanary.aiagent.conversation.ConversationContracts.Page;
import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.domain.ConversationMessageKind;
import com.voltcanary.aiagent.domain.ConversationMessageRole;
import com.voltcanary.aiagent.domain.ConversationRedaction;
import com.voltcanary.aiagent.dto.ExecutePlanResponse;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Scope;
import com.voltcanary.aiagent.settings.ConversationProperties;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.web.JdbcInsertIfAbsent;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/** Short serialized writes; provider and domain calls always happen outside these transactions. */
@Repository
@RequiredArgsConstructor
public class ConversationStore {

    public record Attempt(ConversationRequestStatus status, UUID planId, boolean claimed) {}

    private static final long INITIAL_REVISION = 0;
    private static final long REVISION_STEP = 1;
    private static final int MIN_PAGE_SIZE = 1;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int PAGE_LOOKAHEAD = 1;
    private static final int LAST_ITEM_OFFSET = 1;
    private static final int LATEST_REQUEST_ROWS = 1;
    private static final int MAX_TITLE_CHARACTERS = 65;
    private static final int NO_MATCHING_ROWS = 0;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final ConversationProperties properties;
    private final ObjectMapper mapper;
    private final Clock clock;

    public Conversation create(Scope user, UUID id) {
        Instant now = clock.instant();
        JdbcInsertIfAbsent.insert(
            jdbc,
            "ai_conversations",
            List.of(
                "id",
                "user_id",
                "account_id",
                "title",
                "revision",
                "created_at",
                "updated_at",
                "expires_at"
            ),
            List.of("id"),
            id,
            user.userId(),
            user.accountId(),
            AssistantMessages.NEW_CONVERSATION.text(),
            INITIAL_REVISION,
            time(now),
            time(now),
            time(now.plus(properties.getRetention()))
        );
        var conversation = get(user, id);
        select(user, id);
        return conversation;
    }

    public Conversation get(Scope user, UUID id) {
        var result = jdbc.query(
            "select * from ai_conversations where id=? and user_id=? and account_id=? and expires_at>?",
            (row, index) -> conversation(row),
            id,
            user.userId(),
            user.accountId(),
            time(clock.instant())
        );
        if (result.isEmpty()) {
            throw AiAgentFailure.CONVERSATION_NOT_FOUND.because("Conversation unavailable");
        }
        return result.getFirst();
    }

    public Page<Conversation> list(Scope user, UUID before, int limit) {
        int size = size(limit);
        Conversation cursor = before == null ? null : get(user, before);
        String where = cursor == null ? "" : " and (created_at<? or (created_at=? and id<?))";
        var params = new ArrayList<Object>(
            List.of(user.userId(), user.accountId(), time(clock.instant()))
        );
        if (cursor != null) {
            params.addAll(List.of(time(cursor.createdAt()), time(cursor.createdAt()), cursor.id()));
        }
        params.add(size + PAGE_LOOKAHEAD);
        var rows = jdbc.query(
            "select * from ai_conversations where user_id=? and account_id=? and expires_at>?" +
                where +
                " order by created_at desc,id desc limit ?",
            (row, index) -> conversation(row),
            params.toArray()
        );
        return new Page<>(
            rows.stream().limit(size).toList(),
            rows.size() > size
                ? rows
                      .get(size - LAST_ITEM_OFFSET)
                      .id()
                      .toString()
                : null
        );
    }

    public UUID selected(Scope user) {
        var rows = jdbc.query(
            """
            select s.conversation_id from ai_conversation_selection s join ai_conversations c on c.id=s.conversation_id
            where s.user_id=? and s.account_id=? and c.expires_at>?
            """,
            (row, index) -> row.getObject(1, UUID.class),
            user.userId(),
            user.accountId(),
            time(clock.instant())
        );
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public void select(Scope user, UUID id) {
        get(user, id);
        JdbcInsertIfAbsent.insert(
            jdbc,
            "ai_conversation_selection",
            List.of("user_id", "account_id", "conversation_id"),
            List.of("user_id", "account_id"),
            user.userId(),
            user.accountId(),
            id
        );
        jdbc.update(
            "update ai_conversation_selection set conversation_id=? where user_id=? and account_id=?",
            id,
            user.userId(),
            user.accountId()
        );
    }

    public Page<Message> messages(Scope user, UUID id, long after, int limit) {
        get(user, id);
        int size = size(limit);
        var rows = jdbc.query(
            "select * from ai_conversation_messages where conversation_id=? and sequence>? order by sequence limit ?",
            (row, index) -> message(row),
            id,
            after,
            size + PAGE_LOOKAHEAD
        );
        return new Page<>(
            rows.stream().limit(size).toList(),
            rows.size() > size ? Long.toString(rows.get(size - LAST_ITEM_OFFSET).sequence()) : null
        );
    }

    public Attempt begin(Scope user, UUID id, ConversationContracts.Submit request, String hash) {
        return transactions.execute(status -> {
            lock(user, id);
            var previous = jdbc.query(
                "select * from ai_conversation_requests where conversation_id=? and request_id=?",
                (row, index) -> {
                    if (!hash.equals(row.getString("payload_hash"))) {
                        throw conflict("Request payload changed");
                    }
                    return new Attempt(
                        ConversationRequestStatus.fromStored(row.getString("status")),
                        row.getObject("plan_id", UUID.class),
                        false
                    );
                },
                id,
                request.requestId()
            );
            if (!previous.isEmpty()) {
                return previous.getFirst();
            }
            var current = get(user, id);
            if (current.revision() != request.expectedRevision()) {
                throw conflict("Conversation changed; reload current history");
            }
            Integer pending = jdbc.queryForObject(
                "select count(*) from ai_conversation_requests where conversation_id=? and status=?",
                Integer.class,
                id,
                ConversationRequestStatus.PENDING.name()
            );
            if (pending != null && pending > NO_MATCHING_ROWS) {
                throw conflict("Conversation has a pending request; reload its status");
            }
            Instant now = clock.instant();
            jdbc.update(
                "insert into ai_conversation_requests(conversation_id,request_id,payload_hash,status,lease_until) values(?,?,?,?,?)",
                id,
                request.requestId(),
                hash,
                ConversationRequestStatus.PENDING.name(),
                time(now.plus(properties.getLease()))
            );
            String input =
                request.displayText() == null || request.displayText().isBlank()
                    ? request.text()
                    : request.displayText();
            append(
                id,
                request.requestId(),
                ConversationMessageKind.INPUT,
                input,
                null,
                request.metadata() == null ? null : request.metadata().taskId(),
                ConversationRequestStatus.PENDING.name()
            );
            jdbc.update(
                "update ai_conversation_messages set automatic=? where conversation_id=? and request_id=? and kind=?",
                request.automatic(),
                id,
                request.requestId(),
                ConversationMessageKind.INPUT.name()
            );
            jdbc.update(
                "update ai_conversations set title=? where id=? and not exists (select 1 from ai_conversation_messages where conversation_id=? and kind=? and request_id<>?)",
                ConversationRedaction.text(input).substring(
                    0,
                    Math.min(MAX_TITLE_CHARACTERS, ConversationRedaction.text(input).length())
                ),
                id,
                id,
                ConversationMessageKind.INPUT.name(),
                request.requestId()
            );
            return new Attempt(ConversationRequestStatus.PENDING, null, true);
        });
    }

    public void finish(
        Scope user,
        UUID id,
        UUID request,
        UUID plan,
        UUID task,
        String text,
        ConversationCompletion outcome
    ) {
        transactions.executeWithoutResult(status -> {
            lock(user, id);
            int changed = jdbc.update(
                "update ai_conversation_requests set status=?,plan_id=? where conversation_id=? and request_id=? and status=?",
                outcome.requestStatus().name(),
                plan,
                id,
                request,
                ConversationRequestStatus.PENDING.name()
            );
            if (changed == NO_MATCHING_ROWS) {
                return;
            }
            append(
                id,
                request,
                ConversationMessageKind.REPLY,
                text,
                plan,
                task,
                outcome.requestStatus().name()
            );
            if (plan != null) {
                jdbc.update("update ai_conversations set last_plan_id=? where id=?", plan, id);
            }
        });
    }

    public ConversationRequestStatus pending(Scope user, UUID id) {
        get(user, id);
        var rows = jdbc.query(
            // A finished confirmation must not hide a parallel one that is still executing.
            """
            select status from ai_conversation_requests where conversation_id=?
            order by case when status=? then 0 else 1 end, lease_until desc limit ?
            """,
            (row, index) -> ConversationRequestStatus.fromStored(row.getString(1)),
            id,
            ConversationRequestStatus.PENDING.name(),
            LATEST_REQUEST_ROWS
        );
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** Append receipts after a lost execute response, including after an application restart. Never executes tools. */
    public void reconcile(Scope user, UUID id) {
        transactions.executeWithoutResult(status -> {
            lock(user, id);
            var interrupted = jdbc.query(
                "select request_id from ai_conversation_requests where conversation_id=? and status=? and lease_until<?",
                (row, index) -> row.getObject(1, UUID.class),
                id,
                ConversationRequestStatus.PENDING.name(),
                time(clock.instant())
            );
            for (UUID request : interrupted) {
                jdbc.update(
                    "update ai_conversation_requests set status=? where conversation_id=? and request_id=?",
                    ConversationRequestStatus.UNKNOWN.name(),
                    id,
                    request
                );
                append(
                    id,
                    request,
                    ConversationMessageKind.REPLY,
                    AssistantMessages.THE_REQUEST_WAS_INTERRUPTED_ITS_OUTCOME_IS_UNKNOWN_NO.text(),
                    null,
                    null,
                    ConversationRequestStatus.UNKNOWN.name()
                );
            }
            var receipts = jdbc.query(
                """
                select distinct p.id,p.status,p.result_json from ai_reviewed_plans p
                join ai_conversation_messages m on m.plan_id=p.id
                where m.conversation_id=? and p.user_id=? and p.account_id=?
                and p.status not in (?,?,?)
                and not exists (select 1 from ai_conversation_messages recorded
                where recorded.conversation_id=m.conversation_id and recorded.plan_id=p.id
                and recorded.kind=? and recorded.outcome=p.status)
                """,
                (row, index) ->
                    new Receipt(
                        row.getObject(1, UUID.class),
                        ReviewedPlanStatus.fromWire(row.getString(2)),
                        row.getString(3)
                    ),
                id,
                user.userId(),
                user.accountId(),
                ReviewedPlanStatus.READY.name(),
                ReviewedPlanStatus.NEEDS_INPUT.name(),
                ReviewedPlanStatus.RUNNING.name(),
                ConversationMessageKind.EXECUTION.name()
            );
            for (var receipt : receipts) {
                UUID receiptEvent = UUID.nameUUIDFromBytes(
                    (receipt.plan() + ":" + receipt.status().name()).getBytes(
                        StandardCharsets.UTF_8
                    )
                );
                append(
                    id,
                    receiptEvent,
                    ConversationMessageKind.EXECUTION,
                    executionText(receipt),
                    receipt.plan(),
                    null,
                    receipt.status().name()
                );
            }
        });
    }

    private record Receipt(UUID plan, ReviewedPlanStatus status, String json) {}

    /** Derive durable referents from receipts, including partial plans with a successful create action. */
    public List<ConversationResource> resources(Scope user, UUID id) {
        get(user, id);
        return jdbc
            .query(
                """
                select p.id,p.result_json,max(m.sequence) as message_revision from ai_reviewed_plans p
                join ai_conversation_messages m on m.plan_id=p.id
                where m.conversation_id=? and p.user_id=? and p.account_id=?
                and m.kind=? and p.status in (?,?) and p.result_json is not null
                group by p.id,p.result_json order by message_revision desc
                """,
                (row, index) -> {
                    var result = new ArrayList<ConversationResource>();
                    try {
                        var receipt = mapper.readValue(
                            row.getString("result_json"),
                            ExecutePlanResponse.class
                        );
                        UUID review = row.getObject("id", UUID.class);
                        if (!review.equals(receipt.planId())) {
                            return List.<ConversationResource>of();
                        }
                        for (var action : receipt.actions()) {
                            if (
                                !AgentTool.CREATE_DEVICE.name().equals(action.tool()) ||
                                action.status() != ActionExecutionStatus.SUCCESS ||
                                action.result() == null
                            ) {
                                continue;
                            }
                            Object device = action.result().get("deviceId");
                            if (device == null || action.actionId() == null) {
                                continue;
                            }
                            String name = AssistantMessages.DEVICE.text() + device;
                            if (
                                action.result().get("device") instanceof Map<?, ?> value &&
                                value.get("name") instanceof String label
                            ) {
                                name = label;
                            }
                            Object source = action.result().get("sourceId");
                            result.add(
                                new ConversationResource(
                                    UUID.fromString(device.toString()),
                                    source instanceof String text ? text : null,
                                    name,
                                    review,
                                    action.actionId(),
                                    row.getLong("message_revision")
                                )
                            );
                        }
                    } catch (JsonProcessingException | IllegalArgumentException invalid) {
                        // Malformed legacy receipts cannot become resource identities.
                    }
                    return List.copyOf(result);
                },
                id,
                user.userId(),
                user.accountId(),
                ConversationMessageKind.REPLY.name(),
                ReviewedPlanStatus.SUCCESS.name(),
                ReviewedPlanStatus.PARTIAL_SUCCESS.name()
            )
            .stream()
            .flatMap(List::stream)
            .toList();
    }

    private String executionText(Receipt receipt) {
        try {
            var result = mapper.readValue(receipt.json(), ExecutePlanResponse.class);
            var summaries = result
                .actions()
                .stream()
                .map(action -> action.result() == null ? null : action.result().get("summary"))
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .toList();
            return (
                AssistantMessages.EXECUTION_RESULT.text() +
                receipt.status() +
                (summaries.isEmpty() ? "" : "\n\n" + String.join("\n\n", summaries))
            );
        } catch (Exception unreadable) {
            // The recorded status is still true when the stored details cannot be shown.
            return AssistantMessages.EXECUTION_RESULT.text() + receipt.status();
        }
    }

    @Scheduled(fixedDelayString = "${app.ai.conversations.cleanup-delay:3600000}")
    public void purge() {
        jdbc.update("delete from ai_conversations where expires_at<?", time(clock.instant()));
    }

    private void lock(Scope user, UUID id) {
        var rows = jdbc.query(
            "select id from ai_conversations where id=? and user_id=? and account_id=? and expires_at>? for update",
            (row, index) -> row.getObject(1, UUID.class),
            id,
            user.userId(),
            user.accountId(),
            time(clock.instant())
        );
        if (rows.isEmpty()) {
            throw AiAgentFailure.CONVERSATION_NOT_FOUND.because("Conversation unavailable");
        }
    }

    private void append(
        UUID id,
        UUID request,
        ConversationMessageKind kind,
        String text,
        UUID plan,
        UUID task,
        String outcome
    ) {
        Long revision = jdbc.queryForObject(
            "select revision from ai_conversations where id=?",
            Long.class,
            id
        );
        long next = (revision == null ? INITIAL_REVISION : revision) + REVISION_STEP;
        String safe = ConversationRedaction.text(text);
        Instant now = clock.instant();
        jdbc.update(
            """
            insert into ai_conversation_messages(id,conversation_id,sequence,request_id,role,kind,display_text,redacted,
            plan_id,task_id,turn_id,outcome,created_at) values(?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,
            UUID.randomUUID(),
            id,
            next,
            request,
            kind.role().wireValue(),
            kind.name(),
            safe,
            ConversationRedaction.marked(text, safe),
            plan,
            task,
            kind == ConversationMessageKind.EXECUTION ? null : request,
            outcome,
            time(now)
        );
        jdbc.update(
            "update ai_conversations set revision=?,updated_at=? where id=?",
            next,
            time(now),
            id
        );
    }

    private Conversation conversation(ResultSet row) throws SQLException {
        return new Conversation(
            row.getObject("id", UUID.class),
            row.getString("title"),
            row.getLong("revision"),
            row.getObject("last_plan_id", UUID.class),
            row.getTimestamp("created_at").toInstant(),
            row.getTimestamp("updated_at").toInstant(),
            row.getTimestamp("expires_at").toInstant()
        );
    }

    private Message message(ResultSet row) throws SQLException {
        return new Message(
            row.getObject("id", UUID.class),
            row.getLong("sequence"),
            row.getObject("request_id", UUID.class),
            ConversationMessageRole.fromWire(row.getString("role")),
            ConversationMessageKind.fromStored(row.getString("kind")),
            row.getString("display_text"),
            row.getBoolean("redacted"),
            row.getBoolean("automatic"),
            row.getObject("plan_id", UUID.class),
            row.getObject("task_id", UUID.class),
            row.getObject("turn_id", UUID.class),
            row.getString("outcome"),
            row.getTimestamp("created_at").toInstant()
        );
    }

    private int size(int limit) {
        if (limit < MIN_PAGE_SIZE || limit > MAX_PAGE_SIZE) {
            throw AiAgentFailure.PAGE_INVALID.because("Page size must be 1..100");
        }
        return limit;
    }

    private Timestamp time(Instant instant) {
        return Timestamp.from(instant);
    }

    private ApplicationFailure conflict(String text) {
        return AiAgentFailure.CONVERSATION_CONFLICT.because(text);
    }
}
