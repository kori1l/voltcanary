package com.voltcanary.device.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Which device a request with an idempotency key has created. */
@Repository
@RequiredArgsConstructor
public class DeviceCreationReceiptRepository {

    public record Key(UUID userId, UUID accountId, String value) {}

    public record Receipt(String payloadDigest, UUID deviceId) {}

    private final JdbcTemplate jdbc;

    public Optional<Receipt> find(Key key) {
        return jdbc
            .query(
                "select payload_digest,device_id from device_creation_receipts where user_id=? and account_id=? and idempotency_key=?",
                (row, index) -> new Receipt(row.getString(1), row.getObject(2, UUID.class)),
                key.userId(),
                key.accountId(),
                key.value()
            )
            .stream()
            .findFirst();
    }

    public void insert(Key key, Receipt receipt, Instant createdAt, Instant retainUntil) {
        jdbc.update(
            "insert into device_creation_receipts(user_id,account_id,idempotency_key,payload_digest,device_id,created_at,retain_until) values(?,?,?,?,?,?,?)",
            key.userId(),
            key.accountId(),
            key.value(),
            receipt.payloadDigest(),
            receipt.deviceId(),
            Timestamp.from(createdAt),
            Timestamp.from(retainUntil)
        );
    }

    public void deleteRetainedBefore(Instant now) {
        jdbc.update(
            "delete from device_creation_receipts where retain_until<?",
            Timestamp.from(now)
        );
    }
}
