package com.voltcanary.common.web;

import com.voltcanary.common.business.outbox.EventOutboxStatus;
import java.lang.management.ManagementFactory;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Fenced outbox claiming, publication and retry mechanics shared by owner-specific publishers. */
public final class JdbcOutboxPublisher {

    private static final String SQL_TEMPLATE_TABLE = "device_event_outbox";
    private static final java.util.regex.Pattern TABLE_NAME = java.util.regex.Pattern.compile(
        "[a-z][a-z0-9_]{0," + (EventOutboxPolicy.MAX_TABLE_NAME_CHARACTERS - 1) + "}"
    );

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;

    @FunctionalInterface
    public interface Sender {
        void send(String topic, String key, String payload) throws Exception;
    }

    private final Sender sender;
    private final String table;
    private final Clock clock;
    private final java.util.function.BiConsumer<String, OutboxPublishOutcome> metric;
    private final java.util.function.BiConsumer<OutboxMessage, Exception> failureLog;

    private final String publisherId =
        ManagementFactory.getRuntimeMXBean().getName() + ":" + UUID.randomUUID();

    public JdbcOutboxPublisher(
        JdbcTemplate jdbcTemplate,
        TransactionTemplate transactionTemplate,
        String table,
        Sender sender,
        java.util.function.BiConsumer<String, OutboxPublishOutcome> metric,
        java.util.function.BiConsumer<OutboxMessage, Exception> failureLog
    ) {
        this(
            jdbcTemplate,
            transactionTemplate,
            table,
            sender,
            metric,
            failureLog,
            Clock.systemUTC()
        );
    }

    public JdbcOutboxPublisher(
        JdbcTemplate jdbcTemplate,
        TransactionTemplate transactionTemplate,
        String table,
        Sender sender,
        java.util.function.BiConsumer<String, OutboxPublishOutcome> metric,
        java.util.function.BiConsumer<OutboxMessage, Exception> failureLog,
        Clock clock
    ) {
        this.clock = clock;
        if (!TABLE_NAME.matcher(table).matches()) throw new IllegalArgumentException(
            "Invalid outbox table"
        );
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
        this.table = table;
        this.sender = sender;
        this.metric = metric;
        this.failureLog = failureLog;
    }

    public void publishPending() {
        for (OutboxMessage event : claimPending()) {
            if (!renewClaim(event)) continue;
            try {
                sender.send(event.topic(), event.messageKey(), event.payloadJson());
                markPublished(event);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                markFailed(event, interrupted);
                return;
            } catch (Exception exception) {
                failureLog.accept(event, exception);
                markFailed(event, exception);
            }
        }
    }

    private List<OutboxMessage> claimPending() {
        return transactionTemplate.execute(status -> {
            Instant now = clock.instant();
            Instant staleBefore = now.minus(EventOutboxPolicy.LEASE_TTL);
            List<UUID> ids = claimIds(now, staleBefore);
            if (ids.isEmpty()) {
                return List.of();
            }
            updateClaim(ids, now);
            return loadMessages(ids);
        });
    }

    private List<UUID> claimIds(Instant now, Instant staleBefore) {
        String sql =
            """
            select id
            from device_event_outbox
            where (
                status = ?
                and (next_attempt_at is null or next_attempt_at <= ?)
            ) or (
                status = ?
                and locked_at < ?
            )
            order by created_at asc
            limit ?
            """.replace(SQL_TEMPLATE_TABLE, table) + " for update skip locked";
        return jdbcTemplate.query(
            sql,
            (rs, rowNum) -> rs.getObject("id", UUID.class),
            EventOutboxStatus.PENDING.name(),
            Timestamp.from(now),
            EventOutboxStatus.PROCESSING.name(),
            Timestamp.from(staleBefore),
            EventOutboxPolicy.CLAIM_BATCH_SIZE
        );
    }

    private void updateClaim(List<UUID> ids, Instant now) {
        jdbcTemplate.update(
            """
            update device_event_outbox
            set status = ?,
                locked_at = ?,
                locked_by = ?,
                attempts = attempts + 1,
                last_error = null
            where id in (%s)
            """
                .replace(SQL_TEMPLATE_TABLE, table)
                .formatted(placeholders(ids.size())),
            parameters(ids, EventOutboxStatus.PROCESSING.name(), Timestamp.from(now), publisherId)
        );
    }

    private List<OutboxMessage> loadMessages(List<UUID> ids) {
        return jdbcTemplate.query(
            """
            select id, topic, message_key, payload_json, attempts
            from device_event_outbox
            where id in (%s)
            order by created_at asc
            """
                .replace(SQL_TEMPLATE_TABLE, table)
                .formatted(placeholders(ids.size())),
            (rs, rowNum) ->
                new OutboxMessage(
                    rs.getObject("id", UUID.class),
                    rs.getString("topic"),
                    rs.getString("message_key"),
                    rs.getString("payload_json"),
                    rs.getInt("attempts")
                ),
            ids.toArray()
        );
    }

    private boolean renewClaim(OutboxMessage event) {
        return Boolean.TRUE.equals(
            transactionTemplate.execute(
                status ->
                    jdbcTemplate.update(
                        """
                        update device_event_outbox set locked_at = ?
                        where id = ? and status = ? and locked_by = ? and attempts = ?
                        """.replace(SQL_TEMPLATE_TABLE, table),
                        Timestamp.from(clock.instant()),
                        event.id(),
                        EventOutboxStatus.PROCESSING.name(),
                        publisherId,
                        event.attempts()
                    ) == EventOutboxPolicy.CLAIMED_ROW_COUNT
            )
        );
    }

    private void markPublished(OutboxMessage event) {
        Integer updated = transactionTemplate.execute(status ->
            jdbcTemplate.update(
                """
                update device_event_outbox
                set status = ?, published_at = ?, locked_at = null, locked_by = null, last_error = null
                where id = ? and status = ? and locked_by = ? and attempts = ?
                """.replace(SQL_TEMPLATE_TABLE, table),
                EventOutboxStatus.PUBLISHED.name(),
                Timestamp.from(clock.instant()),
                event.id(),
                EventOutboxStatus.PROCESSING.name(),
                publisherId,
                event.attempts()
            )
        );
        if (Integer.valueOf(EventOutboxPolicy.CLAIMED_ROW_COUNT).equals(updated)) {
            metric.accept(event.topic(), OutboxPublishOutcome.PUBLISHED);
        }
    }

    private void markFailed(OutboxMessage event, Exception exception) {
        EventOutboxStatus nextStatus =
            event.attempts() >= EventOutboxPolicy.MAX_ATTEMPTS
                ? EventOutboxStatus.FAILED
                : EventOutboxStatus.PENDING;
        Instant nextAttemptAt =
            event.attempts() >= EventOutboxPolicy.MAX_ATTEMPTS
                ? null
                : clock
                      .instant()
                      .plus(EventOutboxPolicy.RETRY_DELAY.multipliedBy(event.attempts()));
        Integer updated = transactionTemplate.execute(status ->
            jdbcTemplate.update(
                """
                update device_event_outbox
                set status = ?,
                    next_attempt_at = ?,
                    locked_at = null,
                    locked_by = null,
                    last_error = ?
                where id = ? and status = ? and locked_by = ? and attempts = ?
                """.replace(SQL_TEMPLATE_TABLE, table),
                nextStatus.name(),
                nextAttemptAt == null ? null : Timestamp.from(nextAttemptAt),
                message(exception),
                event.id(),
                EventOutboxStatus.PROCESSING.name(),
                publisherId,
                event.attempts()
            )
        );
        if (Integer.valueOf(EventOutboxPolicy.CLAIMED_ROW_COUNT).equals(updated)) metric.accept(
            event.topic(),
            OutboxPublishOutcome.FAILED
        );
    }

    private String placeholders(int size) {
        return String.join(",", Collections.nCopies(size, "?"));
    }

    private Object[] parameters(List<UUID> ids, Object... prefix) {
        Object[] parameters = new Object[prefix.length + ids.size()];
        System.arraycopy(prefix, 0, parameters, 0, prefix.length);
        for (int index = 0; index < ids.size(); index++) {
            parameters[prefix.length + index] = ids.get(index);
        }
        return parameters;
    }

    private String message(Exception exception) {
        String message = exception.getMessage();
        if (message == null || message.isBlank()) {
            return exception.getClass().getSimpleName();
        }
        return message.length() > EventOutboxPolicy.MAX_ERROR_CHARACTERS
            ? message.substring(0, EventOutboxPolicy.MAX_ERROR_CHARACTERS)
            : message;
    }

    public record OutboxMessage(
        UUID id,
        String topic,
        String messageKey,
        String payloadJson,
        int attempts
    ) {}
}
