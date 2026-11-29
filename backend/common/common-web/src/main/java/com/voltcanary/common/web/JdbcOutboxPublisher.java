package com.voltcanary.common.web;

import java.lang.management.ManagementFactory;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Fenced outbox claiming, publication and retry mechanics shared by owner-specific publishers. */
public final class JdbcOutboxPublisher {

    private static final int BATCH_SIZE = 100;
    private static final int MAX_ATTEMPTS = 5;
    private static final Duration LEASE_TTL = Duration.ofMinutes(2);
    private static final Duration RETRY_DELAY = Duration.ofSeconds(10);

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;

    @FunctionalInterface
    public interface Sender {
        void send(String topic, String key, String payload) throws Exception;
    }

    private final Sender sender;
    private final String table;
    private final java.util.function.BiConsumer<String, String> metric;
    private final java.util.function.BiConsumer<OutboxMessage, Exception> failureLog;

    private final String publisherId =
        ManagementFactory.getRuntimeMXBean().getName() + ":" + UUID.randomUUID();

    public JdbcOutboxPublisher(
        JdbcTemplate jdbcTemplate,
        TransactionTemplate transactionTemplate,
        String table,
        Sender sender,
        java.util.function.BiConsumer<String, String> metric,
        java.util.function.BiConsumer<OutboxMessage, Exception> failureLog
    ) {
        if (!table.matches("[a-z][a-z0-9_]{0,62}")) throw new IllegalArgumentException(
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
            Instant now = Instant.now();
            Instant staleBefore = now.minus(LEASE_TTL);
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
                status = 'PENDING'
                and (next_attempt_at is null or next_attempt_at <= ?)
            ) or (
                status = 'PROCESSING'
                and locked_at < ?
            )
            order by created_at asc
            limit ?
            """.replace("device_event_outbox", table) + " for update skip locked";
        return jdbcTemplate.query(
            sql,
            (rs, rowNum) -> rs.getObject("id", UUID.class),
            Timestamp.from(now),
            Timestamp.from(staleBefore),
            BATCH_SIZE
        );
    }

    private void updateClaim(List<UUID> ids, Instant now) {
        jdbcTemplate.update(
            """
            update device_event_outbox
            set status = 'PROCESSING',
                locked_at = ?,
                locked_by = ?,
                attempts = attempts + 1,
                last_error = null
            where id in (%s)
            """
                .replace("device_event_outbox", table)
                .formatted(placeholders(ids.size())),
            parameters(ids, Timestamp.from(now), publisherId)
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
                .replace("device_event_outbox", table)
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
                        where id = ? and status = 'PROCESSING' and locked_by = ? and attempts = ?
                        """.replace("device_event_outbox", table),
                        Timestamp.from(Instant.now()),
                        event.id(),
                        publisherId,
                        event.attempts()
                    ) == 1
            )
        );
    }

    private void markPublished(OutboxMessage event) {
        Integer updated = transactionTemplate.execute(status ->
            jdbcTemplate.update(
                """
                update device_event_outbox
                set status = 'PUBLISHED', published_at = ?, locked_at = null, locked_by = null, last_error = null
                where id = ? and status = 'PROCESSING' and locked_by = ? and attempts = ?
                """.replace("device_event_outbox", table),
                Timestamp.from(Instant.now()),
                event.id(),
                publisherId,
                event.attempts()
            )
        );
        if (Integer.valueOf(1).equals(updated)) {
            metric.accept(event.topic(), "published");
        }
    }

    private void markFailed(OutboxMessage event, Exception exception) {
        String nextStatus = event.attempts() >= MAX_ATTEMPTS ? "FAILED" : "PENDING";
        Instant nextAttemptAt =
            event.attempts() >= MAX_ATTEMPTS
                ? null
                : Instant.now().plus(RETRY_DELAY.multipliedBy(event.attempts()));
        Integer updated = transactionTemplate.execute(status ->
            jdbcTemplate.update(
                """
                update device_event_outbox
                set status = ?,
                    next_attempt_at = ?,
                    locked_at = null,
                    locked_by = null,
                    last_error = ?
                where id = ? and status = 'PROCESSING' and locked_by = ? and attempts = ?
                """.replace("device_event_outbox", table),
                nextStatus,
                nextAttemptAt == null ? null : Timestamp.from(nextAttemptAt),
                message(exception),
                event.id(),
                publisherId,
                event.attempts()
            )
        );
        if (Integer.valueOf(1).equals(updated)) metric.accept(event.topic(), "failed");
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
        return message.length() > 1000 ? message.substring(0, 1000) : message;
    }

    public record OutboxMessage(
        UUID id,
        String topic,
        String messageKey,
        String payloadJson,
        int attempts
    ) {}
}
