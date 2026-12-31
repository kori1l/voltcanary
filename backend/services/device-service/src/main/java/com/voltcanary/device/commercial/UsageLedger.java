package com.voltcanary.device.commercial;

import static com.voltcanary.device.commercial.Agreements.check;
import static com.voltcanary.device.commercial.Agreements.conflict;

import com.voltcanary.common.business.failure.ApplicationFailure;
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
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.device.commercial.Agreements.Allocation;
import com.voltcanary.device.domain.DeviceFailure;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
@RequiredArgsConstructor
public class UsageLedger {

    private static final int MAX_DIGEST = 128;
    private static final int MAX_SIMULATOR_RUNS = 100;
    private final Agreements agreements;
    private final CommercialPolicy policy;
    private final UsageBalances balances;
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final Clock clock;

    private Decision blocked(UUID account, Allocation a, Instant now, boolean stopped) {
        return blocked(
            a,
            now,
            stopped,
            () ->
                agreements.count(
                    "select count(*) from accounts where id=? and status=?",
                    account,
                    AccountStatus.ACTIVE.name()
                ) > 0
        );
    }

    private Decision blocked(
        Allocation a,
        Instant now,
        boolean stopped,
        BooleanSupplier accountActive
    ) {
        Reason reason = null;
        if (stopped) reason = Reason.STOPPED;
        else if (a == null) reason = Reason.UNASSIGNED;
        else if (!now.isBefore(a.until())) reason = Reason.EXPIRED;
        else if (a.state() == State.SUSPENDED || !accountActive.getAsBoolean()) reason =
            Reason.SUSPENDED;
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

    public record SimulatorRun(UUID account, UUID operation) {
        Request request() {
            return Request.one(account, operation, Meter.SIMULATOR);
        }
    }

    public record SimulatorPermit(UUID account, UUID operation, Permit permit) {}

    /**
     * Gives every run the answer that {@link #reserve} gives for one simulator run. A conflict is
     * an answer for its own run and does not affect the others.
     */
    @Transactional
    public List<SimulatorPermit> reserveSimulatorRuns(List<SimulatorRun> runs) {
        check(
            runs != null &&
                !runs.isEmpty() &&
                runs.size() <= MAX_SIMULATOR_RUNS &&
                runs
                    .stream()
                    .allMatch(
                        run -> run != null && run.account() != null && run.operation() != null
                    )
        );
        boolean stopped = agreements.lock();
        Instant now = clock.instant();
        Set<UUID> accounts = runs.stream().map(SimulatorRun::account).collect(Collectors.toSet());
        var allocations = agreements.at(accounts, now);
        var active = agreements.activeAccounts(accounts);
        var prior = operations(runs);
        Map<UUID, UsageBalances.Balance> balances = new HashMap<>();
        List<SimulatorPermit> permits = new ArrayList<>();
        for (SimulatorRun run : runs) {
            Allocation a = allocations.get(run.account());
            Decision denied = blocked(a, now, stopped, () -> active.contains(run.account()));
            Permit permit;
            if (denied != null) {
                permit = Permit.denied(denied);
            } else {
                Operation known = prior.get(run);
                try {
                    permit =
                        known != null
                            ? replay(run.request(), known, now, () ->
                                  balances.computeIfAbsent(a.agreement(), agreement ->
                                      this.balances.balance(a, Meter.SIMULATOR, now)
                                  )
                              )
                            : reserve(run.request());
                } catch (ApplicationFailure conflict) {
                    if (conflict.code() != DeviceFailure.USAGE_CONFLICT) throw conflict;
                    permit = Permit.denied(CommercialClient.conflict(Meter.SIMULATOR).decision());
                }
                // A new reservation uses a slot, so later answers need a new count.
                if (known == null) balances.clear();
            }
            permits.add(new SimulatorPermit(run.account(), run.operation(), permit));
        }
        return permits;
    }

    private Permit replay(
        Request request,
        Operation prior,
        Instant now,
        Supplier<UsageBalances.Balance> balance
    ) {
        if (!prior.request().equals(request)) conflict();
        if (
            prior.phase() == Phase.RELEASED ||
            (prior.phase() == Phase.RESERVED && !now.isBefore(prior.deadline()))
        ) conflict();
        return new Permit(
            balance.get().check(request.meter(), 0),
            prior.phase(),
            prior.deadline(),
            true
        );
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
            if (prior != null) return replay(request, prior, now, () ->
                balances.balance(a, meter, now)
            );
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
            default -> throw DeviceFailure.USAGE_METER_UNSUPPORTED.because(
                "This meter cannot be reserved"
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
                (row, index) -> operation(row),
                account,
                id
            )
            .stream()
            .findFirst()
            .orElse(null);
    }

    private Map<SimulatorRun, Operation> operations(List<SimulatorRun> runs) {
        return named
            .query(
                "select * from usage_operation where (account_id,operation_id) in (:keys)",
                Map.of(
                    "keys",
                    runs
                        .stream()
                        .map(run -> new Object[] { run.account(), run.operation() })
                        .toList()
                ),
                (row, index) -> operation(row)
            )
            .stream()
            .collect(
                Collectors.toMap(
                    found ->
                        new SimulatorRun(found.request().account(), found.request().operation()),
                    Function.identity()
                )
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
            default -> throw DeviceFailure.USAGE_CONFLICT.because("This meter cannot be settled");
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
