package com.voltcanary.device.repository;

import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.events.identity.AccountStatus;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Stored state that a published source configuration depends on. */
@Repository
@RequiredArgsConstructor
public class SourceRuntimeStateRepository {

    public record OwnerStatuses(AccountStatus account, DeviceStatus device) {}

    public record ProcessingBundle(long generation, String digest) {}

    private final JdbcTemplate jdbc;

    public Optional<OwnerStatuses> ownerStatuses(UUID device, UUID account) {
        return jdbc
            .query(
                "SELECT a.status AS account_status,d.status AS device_status FROM devices d " +
                    "JOIN accounts a ON a.id=d.account_id WHERE d.id=? AND a.id=?",
                (row, index) ->
                    new OwnerStatuses(
                        AccountStatus.valueOf(row.getString("account_status")),
                        DeviceStatus.valueOf(row.getString("device_status"))
                    ),
                device,
                account
            )
            .stream()
            .findFirst();
    }

    public Optional<UUID> accountOf(UUID device) {
        return jdbc
            .queryForList("SELECT account_id FROM devices WHERE id=?", UUID.class, device)
            .stream()
            .findFirst();
    }

    /** @return the payload of the newest event with this key */
    public Optional<String> latestPublication(String topic, String messageKey) {
        return jdbc
            .query(
                "SELECT payload_json FROM device_event_outbox WHERE topic=? AND message_key=? ORDER BY created_at DESC LIMIT 1",
                (row, index) -> row.getString("payload_json"),
                topic,
                messageKey
            )
            .stream()
            .findFirst();
    }

    public Optional<ProcessingBundle> newestBundle(UUID source) {
        return jdbc
            .query(
                "select generation,digest from source_processing_bundles where data_source_id=? order by generation desc limit 1",
                (row, index) ->
                    new ProcessingBundle(row.getLong("generation"), row.getString("digest")),
                source
            )
            .stream()
            .findFirst();
    }
}
