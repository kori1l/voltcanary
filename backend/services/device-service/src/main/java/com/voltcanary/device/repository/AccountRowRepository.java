package com.voltcanary.device.repository;

import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.events.identity.AccountStatus;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.jdbc.DatabaseDriver;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Account statements that must not pass through the persistence context. */
@Repository
public class AccountRowRepository {

    private final JdbcTemplate jdbc;
    private final boolean h2;

    public AccountRowRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        h2 = Boolean.TRUE.equals(
            jdbc.execute(
                (ConnectionCallback<Boolean>) connection ->
                    DatabaseDriver.fromProductName(
                        connection.getMetaData().getDatabaseProductName()
                    ) == DatabaseDriver.H2
            )
        );
    }

    /** Holds the row until the transaction ends. An unknown account locks nothing. */
    public void lock(UUID account) {
        jdbc.query(
            "select id from accounts where id=? for update",
            (row, index) -> row.getObject(1, UUID.class),
            account
        );
    }

    /** Keeps the account that a concurrent request created first. */
    public void insertPersonalIfAbsent(UUID userId, String name, Instant createdAt) {
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(createdAt);
        if (h2) {
            try {
                jdbc.update(
                    "merge into accounts target using (values(?,?,?,?,?,?)) incoming(id,user_id,name,status,created_at,updated_at) " +
                        "on target.user_id=incoming.user_id when not matched then insert(id,user_id,name,status,created_at,updated_at) " +
                        "values(incoming.id,incoming.user_id,incoming.name,incoming.status,incoming.created_at,incoming.updated_at)",
                    id,
                    userId,
                    name,
                    AccountStatus.ACTIVE.name(),
                    now,
                    now
                );
            } catch (DuplicateKeyException concurrentInsert) {
                // H2 statement failures do not poison the transaction; read the committed winner.
            }
        } else {
            jdbc.update(
                "insert into accounts(id,user_id,name,status,created_at,updated_at) values(?,?,?,?,?,?) on conflict(user_id) do nothing",
                id,
                userId,
                name,
                AccountStatus.ACTIVE.name(),
                now,
                now
            );
        }
    }

    /** Accounts with a source whose account or device is not active, in identifier order. */
    public List<UUID> withInactiveSourceOwner(UUID after, int limit) {
        List<Object> arguments = new ArrayList<>(
            List.of(AccountStatus.ACTIVE.name(), DeviceStatus.ACTIVE.name())
        );
        if (after != null) {
            arguments.add(after);
        }
        arguments.add(limit);
        return jdbc.queryForList(
            "SELECT DISTINCT a.id FROM accounts a JOIN devices d ON d.account_id=a.id " +
                "JOIN data_sources s ON s.device_id=d.id WHERE (a.status<>? OR d.status<>?) " +
                (after == null ? "" : "AND a.id>? ") +
                "ORDER BY a.id LIMIT ?",
            UUID.class,
            arguments.toArray()
        );
    }
}
