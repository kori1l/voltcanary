package com.voltcanary.device.commercial;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import com.voltcanary.device.repository.CommercialAgreementRepository;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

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

    private final JdbcTemplate jdbc;
    private final CommercialAgreementRepository history;
    private final ObjectMapper mapper;
    private final CommercialPolicy policy;
    private final Clock clock;
    private static final int MAX_PAYMENT_REFERENCE = 180;
    static final UUID SYSTEM = new UUID(0, 0);

    @Transactional(readOnly = true)
    public List<Revision> revisions(UUID accountId) {
        return history.findByAccount(accountId);
    }

    public boolean lock() {
        return Boolean.TRUE.equals(
            jdbc.queryForObject(
                "select stopped from usage_guard where id=1 for update",
                Boolean.class
            )
        );
    }

    @Transactional
    public void trial(UUID account) {
        lock();
        if (count("select count(*) from usage_allocation where account_id=?", account) > 0) return;
        // SQL timestamps are stored at microsecond precision. Rounding up could make
        // a just-created trial invisible to a second read in the same clock tick.
        Instant now = clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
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
        var overlaps = new java.util.HashSet<UUID>();
        for (var account : a.accounts()) {
            check(
                account != null &&
                    count("select count(*) from accounts where id=?", account.id()) == 1
            );
            overlaps.addAll(
                jdbc.queryForList(
                    """
                    select r.id from usage_revision r join usage_allocation a on r.id=a.revision_id
                    where a.account_id=? and r.starts_at<? and r.ends_at>?
                    """,
                    UUID.class,
                    account.id(),
                    Timestamp.from(a.endsAt()),
                    Timestamp.from(a.startsAt())
                )
            );
        }
        if (!overlaps.equals(request.replaces())) conflict();
        for (var revision : overlaps) {
            var entitled = jdbc.queryForList(
                "select account_id from usage_allocation where revision_id=?",
                UUID.class,
                revision
            );
            if (
                !entitled.stream().allMatch(id -> a.accounts().contains(new AccountRef(id)))
            ) conflict();
            var priorEnd = jdbc.queryForObject(
                "select ends_at from usage_revision where id=?",
                Timestamp.class,
                revision
            );
            if (
                jdbc.update(
                    "update usage_revision set ends_at=? where id=? and starts_at<?",
                    Timestamp.from(a.startsAt()),
                    revision,
                    Timestamp.from(a.startsAt())
                ) != 1
            ) conflict();
            audit(actor, Change.SUPERSEDED, revision, priorEnd);
        }
        if (
            count(
                "select count(*) from usage_revision where agreement_id=? and (payer_id<>? or ends_at>?)",
                a.id(),
                a.payer() == null ? null : a.payer().id(),
                Timestamp.from(a.startsAt())
            ) > 0
        ) conflict();
        insert(actor, a, Change.PROVISIONED);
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
        if (count("select count(*) from usage_revision where id=?", p.id()) != 0) conflict();
        jdbc.update(
            "insert into usage_revision values (?,?,?,?,?,?,?,?,?,?,?)",
            p.id(),
            a.id(),
            a.payer().id(),
            a.payer().paymentReference(),
            p.kind().name(),
            a.state().name(),
            Timestamp.from(a.startsAt()),
            Timestamp.from(a.endsAt()),
            p.periodDays(),
            p.priceMicros(),
            encode(p.ceilings())
        );
        for (var account : a.accounts())
            jdbc.update("insert into usage_allocation values (?,?)", account.id(), p.id());
        audit(actor, action, p.id(), null);
    }

    public Allocation at(UUID account, Instant now) {
        return jdbc
            .query(
                """
                select r.* from usage_revision r join usage_allocation a on a.revision_id=r.id
                where a.account_id=? and r.starts_at<=? order by r.starts_at desc limit 1
                """,
                (r, i) ->
                    new Allocation(
                        r.getObject("agreement_id", UUID.class),
                        r.getObject("id", UUID.class),
                        Plan.valueOf(r.getString("plan_kind")),
                        State.valueOf(r.getString("state")),
                        r.getTimestamp("starts_at").toInstant(),
                        r.getTimestamp("ends_at").toInstant(),
                        r.getInt("period_days"),
                        decode(r.getString("limits_json"))
                    ),
                account,
                Timestamp.from(now)
            )
            .stream()
            .findFirst()
            .orElse(null);
    }

    @Transactional
    public void stop(UUID actor, boolean stopped) {
        lock();
        jdbc.update("update usage_guard set stopped=? where id=1", stopped);
        audit(actor, stopped ? Change.STOPPED : Change.RESUMED, SYSTEM, null);
    }

    public void recordReconciliation(UUID actor) {
        audit(actor, Change.RECONCILED, SYSTEM, null);
    }

    void audit(UUID actor, Change action, UUID subject, Timestamp prior) {
        jdbc.update(
            "insert into usage_audit values (?,?,?,?,?,?)",
            UUID.randomUUID(),
            actor,
            action.name(),
            subject,
            Timestamp.from(clock.instant()),
            prior
        );
    }

    long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private String encode(Map<Meter, Long> caps) {
        try {
            return mapper.writeValueAsString(caps);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
    }

    private Map<Meter, Long> decode(String json) {
        try {
            return mapper.readValue(json, new TypeReference<Map<Meter, Long>>() {});
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    static void conflict() {
        throw new ResponseStatusException(HttpStatus.CONFLICT);
    }

    static void check(boolean valid) {
        if (!valid) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT);
    }
}
