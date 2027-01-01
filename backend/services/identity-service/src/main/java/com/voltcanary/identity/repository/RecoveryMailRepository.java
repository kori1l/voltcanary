package com.voltcanary.identity.repository;

import com.voltcanary.identity.domain.RecoveryMailStatus;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Rows of encrypted messages. A worker changes a row only while it holds the claim. */
@Repository
@RequiredArgsConstructor
public class RecoveryMailRepository {

    public record Due(UUID id, String ciphertext, int attempts) {}

    public record Lease(UUID id, String owner, int attempt) {}

    private final JdbcTemplate jdbc;

    public void insert(UUID id, String ciphertext, Instant createdAt, Instant expiresAt) {
        jdbc.update(
            "insert into recovery_mail_outbox(id,payload_ciphertext,status,attempts,next_attempt_at,created_at,expires_at) values(?,?,?,0,?,?,?)",
            id,
            ciphertext,
            RecoveryMailStatus.PENDING.name(),
            Timestamp.from(createdAt),
            Timestamp.from(createdAt),
            Timestamp.from(expiresAt)
        );
    }

    public void deleteExpired(Instant now) {
        jdbc.update("delete from recovery_mail_outbox where expires_at<=?", Timestamp.from(now));
    }

    /** Locks messages that wait for delivery or whose worker did not finish in time. */
    public List<Due> lockDue(Instant now, Instant staleBefore, int limit) {
        return jdbc.query(
            "select id,payload_ciphertext,attempts from recovery_mail_outbox where expires_at>? and " +
                "((status in (?,?) and next_attempt_at<=?) or (status=? and locked_at<?)) " +
                "order by created_at,id limit ? for update skip locked",
            (rs, index) ->
                new Due(
                    rs.getObject("id", UUID.class),
                    rs.getString("payload_ciphertext"),
                    rs.getInt("attempts")
                ),
            Timestamp.from(now),
            RecoveryMailStatus.PENDING.name(),
            RecoveryMailStatus.RETRYING.name(),
            Timestamp.from(now),
            RecoveryMailStatus.PROCESSING.name(),
            Timestamp.from(staleBefore),
            limit
        );
    }

    public void claim(Lease lease, Instant now) {
        jdbc.update(
            "update recovery_mail_outbox set status=?,attempts=?,locked_at=?,locked_by=? where id=?",
            RecoveryMailStatus.PROCESSING.name(),
            lease.attempt(),
            Timestamp.from(now),
            lease.owner(),
            lease.id()
        );
    }

    public void delivered(Lease lease) {
        jdbc.update(
            "update recovery_mail_outbox set status=?,payload_ciphertext=null,locked_at=null,locked_by=null,last_error_code=null " +
                "where id=? and status=? and locked_by=? and attempts=?",
            RecoveryMailStatus.SENT.name(),
            lease.id(),
            RecoveryMailStatus.PROCESSING.name(),
            lease.owner(),
            lease.attempt()
        );
    }

    public void failed(Lease lease, Instant nextAttemptAt, String errorCode) {
        jdbc.update(
            "update recovery_mail_outbox set status=?,next_attempt_at=?,locked_at=null,locked_by=null,last_error_code=? " +
                "where id=? and status=? and locked_by=? and attempts=?",
            RecoveryMailStatus.RETRYING.name(),
            Timestamp.from(nextAttemptAt),
            errorCode,
            lease.id(),
            RecoveryMailStatus.PROCESSING.name(),
            lease.owner(),
            lease.attempt()
        );
    }
}
