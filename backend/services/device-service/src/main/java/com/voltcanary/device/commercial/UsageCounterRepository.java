package com.voltcanary.device.commercial;

import com.voltcanary.common.web.Commercial.Meter;
import com.voltcanary.common.web.Commercial.Phase;
import com.voltcanary.device.domain.DeviceDeletionStatus;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Counts what an agreement has used. Without an agreement it counts the whole platform. */
@Repository
@RequiredArgsConstructor
class UsageCounterRepository {

    static final UUID GLOBAL = new UUID(0, 0);
    private static final String CURRENT_ACCOUNTS = """
    select a.account_id from usage_allocation a join usage_revision r on a.revision_id=r.id
    where r.agreement_id=? and r.starts_at<=? and r.ends_at>?
    """;

    private final JdbcTemplate jdbc;

    void increment(UUID scope, Meter meter, Instant now) {
        var bucket = Timestamp.from(now.truncatedTo(ChronoUnit.SECONDS));
        if (
            jdbc.update(
                "update usage_rate set consumed=consumed+1 where bucket_start=? and scope_id=? and meter=?",
                bucket,
                scope,
                meter.name()
            ) == 0
        ) jdbc.update("insert into usage_rate values(?,?,?,1)", bucket, scope, meter.name());
    }

    void removeRatesBefore(Instant time) {
        jdbc.update("delete from usage_rate where bucket_start<?", Timestamp.from(time));
    }

    long rate(UUID agreement, Meter meter, Instant now) {
        return count(
            "select coalesce(sum(consumed),0) from usage_rate where bucket_start=? and scope_id=? and meter=?",
            Timestamp.from(now.truncatedTo(ChronoUnit.SECONDS)),
            agreement == null ? GLOBAL : agreement,
            meter.name()
        );
    }

    /** Devices that exist or are still being deleted, and those that are reserved. */
    long devices(UUID agreement, Instant now) {
        long live = count(
            """
            select count(*) from devices d where (d.deleted_at is null or exists
            (select 1 from device_deletions x where x.device_id=d.id and x.status<>?))
            """ + scopeFilter(agreement),
            scoped(agreement, now, DeviceDeletionStatus.COMPLETED.name())
        );
        return (
            live +
            count(
                """
                select coalesce(sum(remaining),0) from usage_operation where meter=? and phase=? and deadline>?
                """ + scopeFilter(agreement),
                scoped(
                    agreement,
                    now,
                    Meter.DEVICE.name(),
                    Phase.RESERVED.name(),
                    Timestamp.from(now)
                )
            )
        );
    }

    long running(UUID agreement, Meter meter, Instant now) {
        return count(
            "select count(*) from usage_operation where meter=? and phase=? and deadline>?" +
                scopeFilter(agreement),
            scoped(agreement, now, meter.name(), Phase.RESERVED.name(), Timestamp.from(now))
        );
    }

    /** Sum of a metered value since the given time; reservations count until they are released. */
    long spent(UUID agreement, Meter meter, Instant since) {
        String value = switch (meter) {
            case TOKENS -> "coalesce(input_tokens+output_tokens,reserved_tokens)";
            case COST_MICROS -> "coalesce(actual_micros,reserved_micros)";
            default -> "units";
        };
        var base = meter == Meter.TOKENS || meter == Meter.COST_MICROS ? Meter.PROVIDER : meter;
        String query =
            "select coalesce(sum(" +
            value +
            "),0) from usage_operation where meter=? and phase<>? and recorded_at>=?";
        if (agreement == null) return count(
            query,
            base.name(),
            Phase.RELEASED.name(),
            Timestamp.from(since)
        );
        return count(
            query + " and agreement_id=?",
            base.name(),
            Phase.RELEASED.name(),
            Timestamp.from(since),
            agreement
        );
    }

    private static String scopeFilter(UUID agreement) {
        return agreement == null ? "" : " and account_id in (" + CURRENT_ACCOUNTS + ")";
    }

    private static Object[] scoped(UUID agreement, Instant now, Object... args) {
        var scoped = new ArrayList<Object>(List.of(args));
        if (agreement != null) scoped.addAll(
            List.of(agreement, Timestamp.from(now), Timestamp.from(now))
        );
        return scoped.toArray();
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }
}
