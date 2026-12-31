package com.voltcanary.device.commercial;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.voltcanary.common.web.Commercial.AccountRef;
import com.voltcanary.common.web.Commercial.Agreement;
import com.voltcanary.common.web.Commercial.Meter;
import com.voltcanary.common.web.Commercial.Payer;
import com.voltcanary.common.web.Commercial.Period;
import com.voltcanary.common.web.Commercial.Plan;
import com.voltcanary.common.web.Commercial.PlanRevision;
import com.voltcanary.common.web.Commercial.State;
import com.voltcanary.device.commercial.CommercialAgreementRepository.AuditEntry;
import com.voltcanary.device.domain.DeviceFailure;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class Agreements {

    public enum Change {
        TRIAL_GRANTED,
        PROVISIONED,
        SUPERSEDED,
        STOPPED,
        RESUMED,
        RECONCILED,
        DEMO_REMOVED,
    }

    public record Provision(Agreement agreement, Set<UUID> replaces) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Revision(
        UUID id,
        UUID agreementId,
        UUID payerId,
        Plan planKind,
        State state,
        Instant startsAt,
        Instant endsAt,
        int periodDays,
        long priceMicros,
        String limitsJson
    ) {}

    public record Allocation(
        UUID agreement,
        UUID revision,
        Plan plan,
        State state,
        Instant from,
        Instant until,
        int days,
        Map<Meter, Long> limits
    ) {
        public Period period(Instant now) {
            var start = from.plus(
                Duration.ofDays((Duration.between(from, now).toDays() / days) * days)
            );
            var end = start.plus(Duration.ofDays(days));
            return new Period(start, end.isAfter(until) ? until : end);
        }
    }

    private final CommercialAgreementRepository history;
    private final CommercialPolicy policy;
    private final Clock clock;
    private static final int MAX_PAYMENT_REFERENCE = 180;
    static final UUID SYSTEM = new UUID(0, 0);

    @Transactional(readOnly = true)
    public List<Revision> revisions(UUID accountId) {
        return history.findByAccount(accountId);
    }

    public boolean lock() {
        return history.lockGuard();
    }

    @Transactional
    public void trial(UUID account) {
        lock();
        if (history.hasAllocation(account)) {
            return;
        }
        // SQL timestamps are stored at microsecond precision. Rounding up could make
        // a just-created trial invisible to a second read in the same clock tick.
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        var plan = new PlanRevision(
            UUID.randomUUID(),
            Plan.TRIAL,
            policy.getTrialPriceMicros(),
            policy.getTrialDays(),
            policy.getTrial()
        );
        insert(
            SYSTEM,
            new Agreement(
                UUID.randomUUID(),
                new Payer(UUID.randomUUID(), null),
                plan,
                now,
                now.plus(Duration.ofDays(plan.periodDays())),
                State.ACTIVE,
                Set.of(new AccountRef(account))
            ),
            Change.TRIAL_GRANTED
        );
    }

    @Transactional
    public void provision(UUID actor, Provision request) {
        lock();
        var a = request.agreement();
        check(
            actor != null &&
                a != null &&
                a.startsAt() != null &&
                a.endsAt() != null &&
                a.endsAt().isAfter(clock.instant()) &&
                a.accounts() != null &&
                !a.accounts().isEmpty() &&
                request.replaces() != null
        );
        check(
            a
                .accounts()
                .stream()
                .allMatch(account -> account != null && account.id() != null)
        );
        List<UUID> accounts = a.accounts().stream().map(AccountRef::id).toList();
        check(history.countAccounts(accounts) == accounts.size());
        Map<UUID, Timestamp> overlaps = history.overlapping(accounts, a.startsAt(), a.endsAt());
        if (!overlaps.keySet().equals(request.replaces())) {
            conflict();
        }
        if (!overlaps.isEmpty()) {
            supersede(actor, overlaps, accounts, a.startsAt());
        }
        if (history.contradicts(a.id(), a.payer() == null ? null : a.payer().id(), a.startsAt())) {
            conflict();
        }
        insert(actor, a, Change.PROVISIONED);
    }

    /** Ends the earlier revisions at the start of the new one. */
    private void supersede(
        UUID actor,
        Map<UUID, Timestamp> priorEnds,
        List<UUID> accounts,
        Instant start
    ) {
        var entitled = history.entitledAccounts(priorEnds.keySet());
        if (!accounts.containsAll(entitled)) {
            conflict();
        }
        int ended = history.endRevisions(priorEnds.keySet(), start);
        if (ended != priorEnds.size()) {
            conflict();
        }
        Timestamp now = Timestamp.from(clock.instant());
        history.audit(
            priorEnds
                .entrySet()
                .stream()
                .map(prior ->
                    new AuditEntry(actor, Change.SUPERSEDED, prior.getKey(), now, prior.getValue())
                )
                .toList()
        );
    }

    private void insert(UUID actor, Agreement a, Change action) {
        var p = a.plan();
        check(
            a.id() != null &&
                !SYSTEM.equals(a.id()) &&
                a.payer() != null &&
                a.payer().id() != null &&
                a.state() != null &&
                (a.payer().paymentReference() == null ||
                    a.payer().paymentReference().length() <= MAX_PAYMENT_REFERENCE) &&
                a.startsAt().isBefore(a.endsAt()) &&
                p != null &&
                p.kind() != null &&
                p.id() != null &&
                p.periodDays() > 0 &&
                p.priceMicros() >= 0 &&
                p.ceilings() != null &&
                Arrays.stream(Meter.values()).allMatch(
                    m -> p.ceilings().get(m) != null && p.ceilings().get(m) >= 0
                )
        );
        if (history.hasRevision(p.id())) {
            conflict();
        }
        history.insert(a);
        audit(actor, action, p.id(), null);
    }

    public Allocation at(UUID account, Instant now) {
        return history.at(account, now);
    }

    /** The newest allocation that has started, for every account that has one. */
    public Map<UUID, Allocation> at(Set<UUID> accounts, Instant now) {
        return history.at(accounts, now);
    }

    Set<UUID> activeAccounts(Set<UUID> accounts) {
        return history.activeAccounts(accounts);
    }

    boolean isActive(UUID account) {
        return history.isActive(account);
    }

    @Transactional
    public void stop(UUID actor, boolean stopped) {
        lock();
        history.setStopped(stopped);
        audit(actor, stopped ? Change.STOPPED : Change.RESUMED, SYSTEM, null);
    }

    public void recordReconciliation(UUID actor) {
        audit(actor, Change.RECONCILED, SYSTEM, null);
    }

    void audit(UUID actor, Change action, UUID subject, Timestamp prior) {
        history.audit(
            List.of(new AuditEntry(actor, action, subject, Timestamp.from(clock.instant()), prior))
        );
    }

    static void conflict() {
        throw DeviceFailure.USAGE_CONFLICT.because(
            "Usage state changed or does not allow this operation"
        );
    }

    static void check(boolean valid) {
        if (!valid) {
            throw DeviceFailure.USAGE_REQUEST_INVALID.because("Invalid commercial request");
        }
    }
}
