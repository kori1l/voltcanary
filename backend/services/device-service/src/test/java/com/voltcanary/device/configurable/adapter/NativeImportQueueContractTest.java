package com.voltcanary.device.configurable.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.voltcanary.device.configurable.port.NativeImportQueue.Pending;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

class NativeImportQueueContractTest {

    private static final Instant NOW = Instant.parse("2026-12-04T00:00:00Z");
    private static final UUID ACTOR = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final long CURRENT_REVISION = 1;
    private EmbeddedDatabase database;
    private JdbcTemplate jdbc;
    private JdbcNativeImportQueue queue;

    @BeforeEach
    void prepareQueueStorage() {
        database = new EmbeddedDatabaseBuilder()
            .generateUniqueName(true)
            .setType(EmbeddedDatabaseType.H2)
            .build();
        jdbc = new JdbcTemplate(database);
        jdbc.execute(
            """
            CREATE TABLE cfg_import_progress(job_id UUID PRIMARY KEY, account_id UUID NOT NULL,
              actor_id UUID NOT NULL, status VARCHAR(24) NOT NULL, revision BIGINT NOT NULL,
              updated_at TIMESTAMP WITH TIME ZONE NOT NULL, worker_retry_after TIMESTAMP WITH TIME ZONE)
            """
        );
        queue = new JdbcNativeImportQueue(jdbc);
    }

    @AfterEach
    void closeStorage() {
        database.shutdown();
    }

    @Test
    void actualQueueSqlKeepsAccountFairnessDueTimeAndDeferralFences() {
        UUID accountA = UUID.randomUUID(),
            accountB = UUID.randomUUID(),
            accountC = UUID.randomUUID();
        UUID firstA = insert(accountA, "RUNNING", NOW.minusSeconds(30), null);
        UUID secondA = insert(accountA, "RUNNING", NOW.minusSeconds(20), null);
        insert(accountB, "PARTIAL", NOW.minusSeconds(100), null);
        UUID dueB = insert(accountB, "RUNNING", NOW.minusSeconds(10), null);
        insert(accountC, "RUNNING", NOW.minusSeconds(40), NOW.plusSeconds(60));
        assertEquals(List.of(firstA, dueB), ids());

        queue.defer(new Pending(firstA, accountA, ACTOR, CURRENT_REVISION), NOW.plusSeconds(60));
        assertEquals(List.of(secondA, dueB), ids());
        queue.defer(new Pending(dueB, accountB, ACTOR, CURRENT_REVISION + 1), NOW.plusSeconds(60));
        queue.defer(new Pending(dueB, accountB, firstA, CURRENT_REVISION), NOW.plusSeconds(60));
        assertNull(retry(dueB));
        jdbc.update("UPDATE cfg_import_progress SET status='SUCCEEDED' WHERE job_id=?", dueB);
        queue.defer(new Pending(dueB, accountB, ACTOR, CURRENT_REVISION), NOW.plusSeconds(60));
        assertNull(retry(dueB));
        assertEquals(List.of(secondA), ids());
    }

    private UUID insert(UUID account, String status, Instant updatedAt, Instant retryAfter) {
        UUID id = UUID.randomUUID();
        jdbc.update(
            "INSERT INTO cfg_import_progress VALUES(?,?,?,?,?,?,?)",
            id,
            account,
            ACTOR,
            status,
            CURRENT_REVISION,
            updatedAt.atOffset(ZoneOffset.UTC),
            retryAfter == null ? null : retryAfter.atOffset(ZoneOffset.UTC)
        );
        return id;
    }

    private List<UUID> ids() {
        return queue.pending(NOW).stream().map(Pending::id).toList();
    }

    private OffsetDateTime retry(UUID id) {
        return jdbc.queryForObject(
            "SELECT worker_retry_after FROM cfg_import_progress WHERE job_id=?",
            OffsetDateTime.class,
            id
        );
    }
}
