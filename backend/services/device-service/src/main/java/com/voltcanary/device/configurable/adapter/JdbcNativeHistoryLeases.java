package com.voltcanary.device.configurable.adapter;

import com.voltcanary.common.events.JsonIntegerRange;
import com.voltcanary.device.configurable.domain.NativeHistoryLeaseStatus;
import com.voltcanary.device.configurable.port.NativeHistoryLeases;
import com.voltcanary.vcl.VclException;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import javax.sql.DataSource;
import lombok.RequiredArgsConstructor;

/** Pins a verified historical cut under the same account fence as generation changes. */
@RequiredArgsConstructor
public final class JdbcNativeHistoryLeases implements NativeHistoryLeases {

    private static final int MIN_DURATION_SECONDS = 60;
    private static final int MAX_DURATION_SECONDS = 86_400;
    private static final int MAX_IDEMPOTENCY_KEY_CHARACTERS = 160;
    private static final int MAX_ACTIVE_LEASES = 100;

    /** What a repeated request must ask for again to receive the same lease. */
    private record Request(
        UUID actor,
        UUID dataset,
        UUID generation,
        long through,
        int durationSeconds
    ) {}

    private final DataSource source;
    private final Clock clock;

    @Override
    public Lease acquire(
        UUID account,
        UUID actor,
        UUID dataset,
        UUID generation,
        long through,
        int durationSeconds,
        String key
    ) {
        requireRequest(through, durationSeconds, key);
        var request = new Request(actor, dataset, generation, through, durationSeconds);
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
            var existing = existing(connection, account, key, request, now);
            if (existing != null) {
                return existing;
            }
            var retained = NativeHistoricalDatasets.load(connection, account, dataset, generation);
            var coverage = NativeHistoryEvidence.verify(connection, retained, through);
            NativeHistoryState.verify(
                connection,
                retained,
                NativeHistoryState.sql(retained, null, coverage.first(), through)
            );
            requireCapacity(connection, account, now);
            UUID id = UUID.randomUUID();
            Instant expiry = clock
                .instant()
                .truncatedTo(ChronoUnit.MICROS)
                .plusSeconds(durationSeconds);
            JdbcNativeDatasetCatalog.execute(
                connection,
                """
                INSERT INTO cfg_native_history_lease(id,account_id,actor_id,dataset_id,generation,through_data_version,
                    idempotency_key,duration_seconds,expires_at) VALUES(?,?,?,?,?,?,?,?,?)
                """,
                id,
                account,
                actor,
                dataset,
                generation,
                through,
                key,
                durationSeconds,
                expiry.atOffset(ZoneOffset.UTC)
            );
            return new Lease(
                id,
                dataset,
                generation,
                through,
                expiry,
                NativeHistoryLeaseStatus.ACTIVE
            );
        });
    }

    private static void requireRequest(long through, int durationSeconds, String key) {
        require(
            through > 0 &&
                through <= JsonIntegerRange.MAX_SAFE_INTEGER &&
                durationSeconds >= MIN_DURATION_SECONDS &&
                durationSeconds <= MAX_DURATION_SECONDS,
            "HISTORY_REQUEST_INVALID"
        );
        require(
            key != null &&
                !key.isBlank() &&
                key.codePointCount(0, key.length()) <= MAX_IDEMPOTENCY_KEY_CHARACTERS &&
                key.indexOf('\0') < 0,
            "IDEMPOTENCY_KEY_INVALID"
        );
    }

    private static Lease existing(
        Connection connection,
        UUID account,
        String key,
        Request request,
        Instant now
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT * FROM cfg_native_history_lease WHERE account_id=? AND idempotency_key=?"
            )
        ) {
            query.setObject(1, account);
            query.setString(2, key);
            try (var row = query.executeQuery()) {
                if (row.next()) {
                    var lease = view(row, now);
                    require(
                        request.actor().equals(row.getObject("actor_id", UUID.class)) &&
                            request.dataset().equals(lease.datasetId()) &&
                            request.generation().equals(lease.generation()) &&
                            request.through() == lease.throughDataVersion() &&
                            request.durationSeconds() == row.getInt("duration_seconds"),
                        "IDEMPOTENCY_KEY_REUSED"
                    );
                    return lease;
                }
            }
        }
        return null;
    }

    private static void requireCapacity(
        Connection connection,
        UUID account,
        Instant now
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT COUNT(*) FROM cfg_native_history_lease WHERE account_id=? AND expires_at>? AND released_at IS NULL"
            )
        ) {
            query.setObject(1, account);
            query.setObject(2, now.atOffset(ZoneOffset.UTC));
            try (var row = query.executeQuery()) {
                row.next();
                require(row.getLong(1) < MAX_ACTIVE_LEASES, "HISTORY_LEASE_QUOTA");
            }
        }
    }

    @Override
    public Lease release(UUID account, UUID actor, UUID dataset, UUID leaseId) {
        return NativeRowUnitOfWork.run(source, account, actor, (connection, scope) -> {
            Instant now = clock.instant();
            var lease = load(connection, account, actor, dataset, leaseId, now);
            if (lease.status() != NativeHistoryLeaseStatus.ACTIVE) {
                return lease;
            }
            JdbcNativeDatasetCatalog.execute(
                connection,
                "UPDATE cfg_native_history_lease SET released_at=? WHERE id=?",
                now.atOffset(ZoneOffset.UTC),
                leaseId
            );
            return load(connection, account, actor, dataset, leaseId, now);
        });
    }

    private static Lease load(
        Connection connection,
        UUID account,
        UUID actor,
        UUID dataset,
        UUID id,
        Instant now
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT * FROM cfg_native_history_lease WHERE account_id=? AND actor_id=? AND dataset_id=? AND id=?"
            )
        ) {
            query.setObject(1, account);
            query.setObject(2, actor);
            query.setObject(3, dataset);
            query.setObject(4, id);
            try (var row = query.executeQuery()) {
                require(row.next(), "HISTORY_LEASE_UNAVAILABLE");
                return view(row, now);
            }
        }
    }

    private static Lease view(ResultSet row, Instant now) throws SQLException {
        Instant expiry = row.getObject("expires_at", OffsetDateTime.class).toInstant();
        return new Lease(
            row.getObject("id", UUID.class),
            row.getObject("dataset_id", UUID.class),
            row.getObject("generation", UUID.class),
            row.getLong("through_data_version"),
            expiry,
            status(row.getObject("released_at") != null, expiry, now)
        );
    }

    private static NativeHistoryLeaseStatus status(boolean released, Instant expiry, Instant now) {
        if (released) {
            return NativeHistoryLeaseStatus.RELEASED;
        }
        return now.isBefore(expiry)
            ? NativeHistoryLeaseStatus.ACTIVE
            : NativeHistoryLeaseStatus.EXPIRED;
    }

    private static void require(boolean condition, String code) {
        if (!condition) {
            throw new VclException(code, "");
        }
    }
}
