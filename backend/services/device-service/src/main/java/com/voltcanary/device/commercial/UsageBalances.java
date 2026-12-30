package com.voltcanary.device.commercial;

import com.voltcanary.common.web.Commercial.Decision;
import com.voltcanary.common.web.Commercial.Meter;
import com.voltcanary.common.web.Commercial.Phase;
import com.voltcanary.common.web.Commercial.Reason;
import com.voltcanary.common.web.Commercial.Recovery;
import com.voltcanary.device.commercial.Agreements.Allocation;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** All reads run inside the same transaction as the usage guard. */
@Component
@RequiredArgsConstructor
class UsageBalances {

    private enum DeletionStatus {
        PENDING,
        COMPLETED,
    }

    static final UUID GLOBAL = new UUID(0, 0);
    private static final String CURRENT_ACCOUNTS = """
    select a.account_id from usage_allocation a join usage_revision r on a.revision_id=r.id
    where r.agreement_id=? and r.starts_at<=? and r.ends_at>?
    """;
    private final Agreements agreements;
    private final CommercialPolicy policy;

    record Balance(long pool, long global, Instant reset) {
        long left() {
            return Math.max(0, Math.min(pool, global));
        }

        Decision check(Meter meter, long requested) {
            if (requested <= left()) return new Decision(
                Reason.AVAILABLE,
                Recovery.CONTINUE,
                meter,
                left() - requested,
                reset
            );
            return new Decision(
                global < requested ? Reason.GLOBAL_LIMIT : Reason.EXHAUSTED,
                global < requested ? Recovery.RETRY_LATER : Recovery.WAIT_OR_UPGRADE,
                meter,
                left(),
                reset
            );
        }
    }

    Balance balance(Allocation a, Meter meter, Instant now) {
        long pool = a.limits().get(meter);
        long global = policy.getGlobal().getOrDefault(meter, 0L);
        Instant reset = a.period(now).end();
        if (rate(meter)) reset = now.truncatedTo(ChronoUnit.SECONDS).plusSeconds(1);
        else if (
            meter == Meter.DEVICE || meter == Meter.SIMULATOR || meter == Meter.CONCURRENCY
        ) reset = null;
        long poolLeft = pool - used(a, meter, now);
        long globalLeft = global - used(null, meter, now);
        if (reset != null && !rate(meter) && globalLeft < poolLeft) reset = now
            .truncatedTo(ChronoUnit.DAYS)
            .plus(1, ChronoUnit.DAYS);
        return new Balance(poolLeft, globalLeft, reset);
    }

    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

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

    boolean rate(Meter meter) {
        return meter == Meter.INGRESS || meter == Meter.OUTBOUND;
    }

    long used(Allocation a, Meter meter, Instant now) {
        var time = Timestamp.from(now);
        if (rate(meter)) return agreements.count(
            "select coalesce(sum(consumed),0) from usage_rate where bucket_start=? and scope_id=? and meter=?",
            Timestamp.from(now.truncatedTo(ChronoUnit.SECONDS)),
            a == null ? GLOBAL : a.agreement(),
            meter.name()
        );
        if (meter == Meter.RETENTION_DAYS || meter == Meter.SIMULATOR_SECONDS) return 0;
        String filter = a == null ? "" : " and account_id in (" + CURRENT_ACCOUNTS + ")";
        Object[] scope = a == null ? new Object[] {} : new Object[] { a.agreement(), time, time };
        if (meter == Meter.DEVICE) {
            var liveArgs = new java.util.ArrayList<Object>(
                java.util.List.of(DeletionStatus.COMPLETED.name())
            );
            liveArgs.addAll(java.util.List.of(scope));
            long live = agreements.count(
                """
                select count(*) from devices d where (d.deleted_at is null or exists
                (select 1 from device_deletions x where x.device_id=d.id and x.status<>?))
                """ + filter,
                liveArgs.toArray()
            );
            var args = new java.util.ArrayList<Object>(
                java.util.List.of(Meter.DEVICE.name(), Phase.RESERVED.name(), time)
            );
            args.addAll(java.util.List.of(scope));
            return (
                live +
                agreements.count(
                    """
                    select coalesce(sum(remaining),0) from usage_operation where meter=? and phase=? and deadline>?
                    """ + filter,
                    args.toArray()
                )
            );
        }
        if (meter == Meter.CONCURRENCY || meter == Meter.SIMULATOR) {
            var args = new java.util.ArrayList<Object>(
                java.util.List.of(
                    (meter == Meter.CONCURRENCY ? Meter.PROVIDER : Meter.SIMULATOR).name(),
                    Phase.RESERVED.name(),
                    time
                )
            );
            args.addAll(java.util.List.of(scope));
            return agreements.count(
                "select count(*) from usage_operation where meter=? and phase=? and deadline>?" +
                    filter,
                args.toArray()
            );
        }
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
        if (a == null) return agreements.count(
            query,
            base.name(),
            Phase.RELEASED.name(),
            Timestamp.from(now.truncatedTo(ChronoUnit.DAYS))
        );
        return agreements.count(
            query + " and agreement_id=?",
            base.name(),
            Phase.RELEASED.name(),
            Timestamp.from(a.period(now).start()),
            a.agreement()
        );
    }
}
