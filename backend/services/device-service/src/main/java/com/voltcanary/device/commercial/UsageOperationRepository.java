package com.voltcanary.device.commercial;

import com.voltcanary.common.web.Commercial.Meter;
import com.voltcanary.common.web.Commercial.Outcome;
import com.voltcanary.common.web.Commercial.Phase;
import com.voltcanary.common.web.Commercial.Request;
import com.voltcanary.common.web.Commercial.Settlement;
import com.voltcanary.device.commercial.Agreements.Allocation;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** Stored operations of the usage ledger. Every caller holds the usage guard. */
@Repository
@RequiredArgsConstructor
class UsageOperationRepository {

    private static final int CONSUMED = 1;

    record Key(UUID account, UUID operation) {}

    record Operation(
        Request request,
        Phase phase,
        Instant deadline,
        long remaining,
        Settlement result
    ) {}

    /** Phase of a new operation and the time until which it stays reserved. */
    record Reservation(Phase phase, Instant deadline) {}

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    void insert(Request request, Allocation a, Reservation reservation, Instant now) {
        jdbc.update(
            """
            insert into usage_operation(account_id,operation_id,revision_id,agreement_id,period_start,recorded_at,meter,
                digest,phase,units,remaining,reserved_tokens,reserved_micros,deadline) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,
            request.account(),
            request.operation(),
            a.revision(),
            a.agreement(),
            Timestamp.from(a.period(now).start()),
            Timestamp.from(now),
            request.meter().name(),
            request.digest(),
            reservation.phase().name(),
            request.units(),
            request.units(),
            request.tokens(),
            request.micros(),
            Timestamp.from(reservation.deadline())
        );
    }

    Operation find(UUID account, UUID id) {
        return jdbc
            .query(
                "select * from usage_operation where account_id=? and operation_id=?",
                (row, index) -> operation(row),
                account,
                id
            )
            .stream()
            .findFirst()
            .orElse(null);
    }

    List<Operation> findAll(Collection<Key> keys) {
        return named.query(
            "select * from usage_operation where (account_id,operation_id) in (:keys)",
            Map.of(
                "keys",
                keys
                    .stream()
                    .map(key -> new Object[] { key.account(), key.operation() })
                    .toList()
            ),
            (row, index) -> operation(row)
        );
    }

    private static Operation operation(ResultSet r) throws SQLException {
        UUID account = r.getObject("account_id", UUID.class);
        UUID id = r.getObject("operation_id", UUID.class);
        return new Operation(
            new Request(
                account,
                id,
                Meter.valueOf(r.getString("meter")),
                r.getLong("units"),
                r.getLong("reserved_tokens"),
                r.getLong("reserved_micros"),
                r.getString("digest")
            ),
            Phase.valueOf(r.getString("phase")),
            r.getTimestamp("deadline").toInstant(),
            r.getLong("remaining"),
            r.getString("outcome") == null
                ? null
                : new Settlement(
                      account,
                      id,
                      Outcome.valueOf(r.getString("outcome")),
                      r.getObject("input_tokens", Long.class),
                      r.getObject("output_tokens", Long.class),
                      r.getObject("actual_micros", Long.class)
                  )
        );
    }

    void settle(Settlement result, Phase phase) {
        jdbc.update(
            """
            update usage_operation set phase=?,outcome=?,input_tokens=?,output_tokens=?,actual_micros=?
            where account_id=? and operation_id=?
            """,
            phase.name(),
            result.outcome().name(),
            result.inputTokens(),
            result.outputTokens(),
            result.micros(),
            result.account(),
            result.operation()
        );
    }

    /** Moves the reservations of a meter that passed their deadline. */
    void expire(Meter meter, Phase phase, Instant now) {
        jdbc.update(
            """
            update usage_operation set phase=? where meter=? and phase=? and deadline<=?
            """,
            phase.name(),
            meter.name(),
            Phase.RESERVED.name(),
            Timestamp.from(now)
        );
    }

    /** A reservation of devices counts once one of its devices exists. */
    void expireDevices(Instant now) {
        jdbc.update(
            """
            update usage_operation o set phase=case when exists(select 1 from usage_device d
                where d.operation_id=o.operation_id and d.account_id=o.account_id) then ? else ? end
            where meter=? and phase=? and deadline<=?
            """,
            Phase.COMMITTED.name(),
            Phase.RELEASED.name(),
            Meter.DEVICE.name(),
            Phase.RESERVED.name(),
            Timestamp.from(now)
        );
    }

    /** Takes one device from a reservation that belongs to the current revision. */
    boolean consumeDevice(UUID account, UUID operation, UUID revision, Instant now) {
        return (
            jdbc.update(
                """
                update usage_operation set phase=case when remaining=1 then ? else ? end, remaining=remaining-1
                where account_id=? and operation_id=? and meter=? and phase=? and remaining>0 and deadline>? and revision_id=?
                """,
                Phase.COMMITTED.name(),
                Phase.RESERVED.name(),
                account,
                operation,
                Meter.DEVICE.name(),
                Phase.RESERVED.name(),
                Timestamp.from(now),
                revision
            ) == CONSUMED
        );
    }
}
