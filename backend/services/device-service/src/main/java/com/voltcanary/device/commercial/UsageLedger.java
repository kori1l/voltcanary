package com.voltcanary.device.commercial;

import static com.voltcanary.device.commercial.Agreements.check;
import static com.voltcanary.device.commercial.Agreements.conflict;

import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.web.Commercial.Allowance;
import com.voltcanary.common.web.Commercial.Decision;
import com.voltcanary.common.web.Commercial.Meter;
import com.voltcanary.common.web.Commercial.Outcome;
import com.voltcanary.common.web.Commercial.Permit;
import com.voltcanary.common.web.Commercial.Phase;
import com.voltcanary.common.web.Commercial.Reason;
import com.voltcanary.common.web.Commercial.Recovery;
import com.voltcanary.common.web.Commercial.Request;
import com.voltcanary.common.web.Commercial.Settlement;
import com.voltcanary.common.web.Commercial.State;
import com.voltcanary.device.commercial.Agreements.Allocation;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
@RequiredArgsConstructor
public class UsageLedger {

    private static final int MAX_DIGEST = 128;
    private final Agreements agreements;
    private final CommercialPolicy policy;
    private final UsageBalances balances;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    private Decision blocked(UUID account, Allocation a, Instant now, boolean stopped) {
        Reason reason = null;
        if (stopped) reason = Reason.STOPPED;
        else if (a == null) reason = Reason.UNASSIGNED;
        else if (!now.isBefore(a.until())) reason = Reason.EXPIRED;
        else if (
            a.state() == State.SUSPENDED ||
            agreements.count(
                "select count(*) from accounts where id=? and status=?",
                account,
                AccountStatus.ACTIVE.name()
            ) == 0
        ) reason = Reason.SUSPENDED;
        return reason == null
            ? null
            : new Decision(reason, Recovery.CONTACT_OPERATOR, null, 0, null);
    }

    @Transactional
    public Allowance allowance(UUID account) {
        boolean stopped = agreements.lock();
        var now = clock.instant();
        var a = agreements.at(account, now);
        var denied = blocked(account, a, now, stopped);
        if (denied != null) return new Allowance(
            a == null ? null : a.plan(),
            a == null ? null : a.period(now.isBefore(a.until()) ? now : a.until().minusNanos(1)),
            denied,
            Map.of()
        );
        var left = new EnumMap<Meter, Long>(Meter.class);
        Decision decision = new Decision(
            Reason.AVAILABLE,
            Recovery.CONTINUE,
            null,
            0,
            a.period(now).end()
        );
        for (var meter : Meter.values()) {
            var b = balances.balance(a, meter, now);
            left.put(meter, b.left());
            if (decision.allowed() && b.left() == 0) decision = b.check(meter, 1);
        }
        return new Allowance(a.plan(), a.period(now), decision, left);
    }

    @Transactional
    public Permit reserve(Request request) {
        check(
            request.account() != null &&
                request.operation() != null &&
                request.meter() != null &&
                request.units() > 0 &&
                request.tokens() >= 0 &&
                request.micros() >= 0 &&
                request.digest() != null &&
                !request.digest().isBlank() &&
                request.digest().length() <= MAX_DIGEST &&
                (request.meter() == Meter.DEVICE || request.units() == 1)
        );
        boolean stopped = agreements.lock();
        Instant now = clock.instant();
        Allocation a = agreements.at(request.account(), now);
        Decision denied = blocked(request.account(), a, now, stopped);
        if (denied != null) return Permit.denied(denied);
        Meter meter = request.meter();
        if (!balances.rate(meter)) {
            var prior = find(request.account(), request.operation());
            if (prior != null) {
                if (!prior.request().equals(request)) conflict();
                if (
                    prior.phase() == Phase.RELEASED ||
                    (prior.phase() == Phase.RESERVED && !now.isBefore(prior.deadline()))
                ) conflict();
                return new Permit(
                    balances.balance(a, meter, now).check(meter, 0),
                    prior.phase(),
                    prior.deadline(),
                    true
                );
            }
        }
        var decision = balances.balance(a, meter, now).check(meter, request.units());
        if (!decision.allowed()) return Permit.denied(decision);
        Phase phase = Phase.COMMITTED;
        Instant deadline = a.until();
        switch (meter) {
            case INGRESS, OUTBOUND -> {
                balances.increment(a.agreement(), meter, now);
                balances.increment(UsageBalances.GLOBAL, meter, now);
                if (meter == Meter.INGRESS) {
                    var days = balances.balance(a, Meter.RETENTION_DAYS, now);
                    if (days.left() == 0) return Permit.denied(days.check(Meter.RETENTION_DAYS, 1));
                    return new Permit(
                        decision,
                        phase,
                        decision.resetAt(),
                        false,
                        now.minus(days.left(), ChronoUnit.DAYS)
                    );
                }
                return new Permit(decision, phase, decision.resetAt(), false);
            }
            case DEVICE, PROVIDER -> {
                phase = Phase.RESERVED;
                deadline = now.plus(policy.getReservationLifetime());
                if (deadline.isAfter(a.period(now).end())) deadline = a.period(now).end();
                if (meter == Meter.PROVIDER) {
                    for (var cap : java.util.List.of(
                        Meter.CONCURRENCY,
                        Meter.TOKENS,
                        Meter.COST_MICROS
                    )) {
                        var amount = switch (cap) {
                            case TOKENS -> request.tokens();
                            case COST_MICROS -> request.micros();
                            default -> 1L;
                        };
                        var limit = balances.balance(a, cap, now).check(cap, amount);
                        if (!limit.allowed()) return Permit.denied(limit);
                    }
                }
            }
            case SIMULATOR -> {
                var seconds = balances.balance(a, Meter.SIMULATOR_SECONDS, now);
                if (seconds.left() == 0) return Permit.denied(
                    seconds.check(Meter.SIMULATOR_SECONDS, 1)
                );
                phase = Phase.RESERVED;
                deadline = now.plusSeconds(seconds.left());
                if (deadline.isAfter(a.until())) deadline = a.until();
            }
            case TURN, NOTIFICATION -> {
            }
            default -> throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST
            );
        }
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
            meter.name(),
            request.digest(),
            phase.name(),
            request.units(),
            request.units(),
            request.tokens(),
            request.micros(),
            Timestamp.from(deadline)
        );
        return new Permit(decision, phase, deadline, false);
    }

    record Operation(
        Request request,
        Phase phase,
        Instant deadline,
        long remaining,
        Settlement result
    ) {}

    Operation find(UUID account, UUID id) {
        return jdbc
            .query(
                "select * from usage_operation where account_id=? and operation_id=?",
                (r, i) ->
                    new Operation(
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
                    ),
                account,
                id
            )
            .stream()
            .findFirst()
            .orElse(null);
    }

    @Transactional
    public void finish(Settlement result) {
        agreements.lock();
        check(
            result.outcome() != null &&
                nonnegative(result.inputTokens()) &&
                nonnegative(result.outputTokens()) &&
                nonnegative(result.micros())
        );
        var op = find(result.account(), result.operation());
        if (op == null) conflict();
        if (
            Objects.equals(op.result(), result) ||
            (op.request().meter() == Meter.DEVICE && op.phase() == Phase.COMMITTED)
        ) return;
        if (op.phase() != Phase.RESERVED && op.phase() != Phase.UNCERTAIN) conflict();
        var phase = switch (op.request().meter()) {
            case DEVICE -> op.remaining() == op.request().units()
                ? Phase.RELEASED
                : Phase.COMMITTED;
            case SIMULATOR -> Phase.RELEASED;
            case PROVIDER -> result.outcome() == Outcome.CANCELLED
                ? Phase.RELEASED
                : Phase.COMMITTED;
            default -> throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT
            );
        };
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
        if (
            op.request().meter() == Meter.PROVIDER &&
            balances.used(null, Meter.COST_MICROS, clock.instant()) >=
                policy.getProviderWarningMicros()
        ) log.warn("Commercial provider spend threshold reached for UTC day");
    }

    private boolean nonnegative(Long value) {
        return value == null || value >= 0;
    }

    @Scheduled(
        initialDelayString = "${app.commercial.reconcile-ms:60000}",
        fixedDelayString = "${app.commercial.reconcile-ms:60000}"
    )
    @Transactional
    public void reconcile() {
        agreements.lock();
        var now = Timestamp.from(clock.instant());
        jdbc.update(
            """
            update usage_operation set phase=? where meter=? and phase=? and deadline<=?
            """,
            Phase.UNCERTAIN.name(),
            Meter.PROVIDER.name(),
            Phase.RESERVED.name(),
            now
        );
        jdbc.update(
            """
            update usage_operation set phase=? where meter=? and phase=? and deadline<=?
            """,
            Phase.RELEASED.name(),
            Meter.SIMULATOR.name(),
            Phase.RESERVED.name(),
            now
        );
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
            now
        );
        jdbc.update(
            "delete from usage_rate where bucket_start<?",
            Timestamp.from(clock.instant().minus(policy.getReservationLifetime()))
        );
    }
}
