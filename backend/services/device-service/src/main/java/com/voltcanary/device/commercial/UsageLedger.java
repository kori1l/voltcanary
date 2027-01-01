package com.voltcanary.device.commercial;

import static com.voltcanary.device.commercial.Agreements.check;
import static com.voltcanary.device.commercial.Agreements.conflict;

import com.voltcanary.common.business.failure.ApplicationFailure;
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
import com.voltcanary.device.commercial.UsageOperationRepository.Key;
import com.voltcanary.device.commercial.UsageOperationRepository.Operation;
import com.voltcanary.device.commercial.UsageOperationRepository.Reservation;
import com.voltcanary.device.domain.DeviceFailure;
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
    private final UsageCounterRepository counters;
    private final UsageOperationRepository operations;
    private final Clock clock;

    private Decision blocked(UUID account, Allocation a, Instant now, boolean stopped) {
        return blocked(a, now, stopped, () -> agreements.isActive(account));
    }

    private Decision blocked(
        Allocation a,
        Instant now,
        boolean stopped,
        BooleanSupplier accountActive
    ) {
        Reason reason = null;
        if (stopped) {
            reason = Reason.STOPPED;
        } else if (a == null) {
            reason = Reason.UNASSIGNED;
        } else if (!now.isBefore(a.until())) {
            reason = Reason.EXPIRED;
        } else if (a.state() == State.SUSPENDED || !accountActive.getAsBoolean()) {
            reason = Reason.SUSPENDED;
        }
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
        if (denied != null) {
            return new Allowance(
                a == null ? null : a.plan(),
                a == null
                    ? null
                    : a.period(now.isBefore(a.until()) ? now : a.until().minusNanos(1)),
                denied,
                Map.of()
            );
        }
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
            if (decision.allowed() && b.left() == 0) {
                decision = b.check(meter, 1);
            }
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
        var prior = prior(runs);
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
                    if (conflict.code() != DeviceFailure.USAGE_CONFLICT) {
                        throw conflict;
                    }
                    permit = Permit.denied(CommercialClient.conflict(Meter.SIMULATOR).decision());
                }
                // A new reservation uses a slot, so later answers need a new count.
                if (known == null) {
                    balances.clear();
                }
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
        if (!prior.request().equals(request)) {
            conflict();
        }
        if (
            prior.phase() == Phase.RELEASED ||
            (prior.phase() == Phase.RESERVED && !now.isBefore(prior.deadline()))
        ) {
            conflict();
        }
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
        if (denied != null) {
            return Permit.denied(denied);
        }
        Meter meter = request.meter();
        if (!balances.rate(meter)) {
            var prior = operations.find(request.account(), request.operation());
            if (prior != null) {
                return replay(request, prior, now, () -> balances.balance(a, meter, now));
            }
        }
        var decision = balances.balance(a, meter, now).check(meter, request.units());
        if (!decision.allowed()) {
            return Permit.denied(decision);
        }
        return switch (meter) {
            case INGRESS, OUTBOUND -> count(a, meter, decision, now);
            case DEVICE -> record(request, a, decision, reservation(a, now), now);
            case PROVIDER -> {
                Decision limited = providerLimit(request, a, now);
                yield limited != null
                    ? Permit.denied(limited)
                    : record(request, a, decision, reservation(a, now), now);
            }
            case SIMULATOR -> simulate(request, a, decision, now);
            case TURN, NOTIFICATION -> record(
                request,
                a,
                decision,
                new Reservation(Phase.COMMITTED, a.until()),
                now
            );
            default -> throw DeviceFailure.USAGE_METER_UNSUPPORTED.because(
                "This meter cannot be reserved"
            );
        };
    }

    /** Rates are counted per second and leave no operation behind. */
    private Permit count(Allocation a, Meter meter, Decision decision, Instant now) {
        counters.increment(a.agreement(), meter, now);
        counters.increment(UsageCounterRepository.GLOBAL, meter, now);
        if (meter != Meter.INGRESS) {
            return new Permit(decision, Phase.COMMITTED, decision.resetAt(), false);
        }
        var days = balances.balance(a, Meter.RETENTION_DAYS, now);
        if (days.left() == 0) {
            return Permit.denied(days.check(Meter.RETENTION_DAYS, 1));
        }
        return new Permit(
            decision,
            Phase.COMMITTED,
            decision.resetAt(),
            false,
            now.minus(days.left(), ChronoUnit.DAYS)
        );
    }

    private Reservation reservation(Allocation a, Instant now) {
        Instant deadline = now.plus(policy.getReservationLifetime());
        Instant periodEnd = a.period(now).end();
        return new Reservation(Phase.RESERVED, deadline.isAfter(periodEnd) ? periodEnd : deadline);
    }

    /** @return the first exhausted limit of a provider call, or null */
    private Decision providerLimit(Request request, Allocation a, Instant now) {
        for (var cap : List.of(Meter.CONCURRENCY, Meter.TOKENS, Meter.COST_MICROS)) {
            var amount = switch (cap) {
                case TOKENS -> request.tokens();
                case COST_MICROS -> request.micros();
                default -> 1L;
            };
            var limit = balances.balance(a, cap, now).check(cap, amount);
            if (!limit.allowed()) {
                return limit;
            }
        }
        return null;
    }

    private Permit simulate(Request request, Allocation a, Decision decision, Instant now) {
        var seconds = balances.balance(a, Meter.SIMULATOR_SECONDS, now);
        if (seconds.left() == 0) {
            return Permit.denied(seconds.check(Meter.SIMULATOR_SECONDS, 1));
        }
        Instant deadline = now.plusSeconds(seconds.left());
        return record(
            request,
            a,
            decision,
            new Reservation(Phase.RESERVED, deadline.isAfter(a.until()) ? a.until() : deadline),
            now
        );
    }

    private Permit record(
        Request request,
        Allocation a,
        Decision decision,
        Reservation reservation,
        Instant now
    ) {
        operations.insert(request, a, reservation, now);
        return new Permit(decision, reservation.phase(), reservation.deadline(), false);
    }

    private Map<SimulatorRun, Operation> prior(List<SimulatorRun> runs) {
        return operations
            .findAll(
                runs
                    .stream()
                    .map(run -> new Key(run.account(), run.operation()))
                    .toList()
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

    @Transactional
    public void finish(Settlement result) {
        agreements.lock();
        check(
            result.outcome() != null &&
                nonnegative(result.inputTokens()) &&
                nonnegative(result.outputTokens()) &&
                nonnegative(result.micros())
        );
        var op = operations.find(result.account(), result.operation());
        if (op == null) {
            conflict();
        }
        if (
            Objects.equals(op.result(), result) ||
            (op.request().meter() == Meter.DEVICE && op.phase() == Phase.COMMITTED)
        ) {
            return;
        }
        if (op.phase() != Phase.RESERVED && op.phase() != Phase.UNCERTAIN) {
            conflict();
        }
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
        operations.settle(result, phase);
        if (
            op.request().meter() == Meter.PROVIDER &&
            balances.used(null, Meter.COST_MICROS, clock.instant()) >=
                policy.getProviderWarningMicros()
        ) {
            log.warn("Commercial provider spend threshold reached for UTC day");
        }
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
        var now = clock.instant();
        operations.expire(Meter.PROVIDER, Phase.UNCERTAIN, now);
        operations.expire(Meter.SIMULATOR, Phase.RELEASED, now);
        operations.expireDevices(now);
        counters.removeRatesBefore(clock.instant().minus(policy.getReservationLifetime()));
    }
}
