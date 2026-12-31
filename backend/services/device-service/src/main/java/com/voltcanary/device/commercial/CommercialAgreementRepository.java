package com.voltcanary.device.commercial;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.web.Commercial.Agreement;
import com.voltcanary.common.web.Commercial.Meter;
import com.voltcanary.common.web.Commercial.Plan;
import com.voltcanary.common.web.Commercial.State;
import com.voltcanary.device.commercial.Agreements.Allocation;
import com.voltcanary.device.commercial.Agreements.Change;
import com.voltcanary.device.commercial.Agreements.Revision;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class CommercialAgreementRepository {

    record AuditEntry(UUID actor, Change action, UUID subject, Timestamp at, Timestamp priorEnd) {}

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final ObjectMapper mapper;

    public List<Revision> findByAccount(UUID accountId) {
        return jdbc.query(
            """
            select r.id, r.agreement_id, r.payer_id, r.plan_kind, r.state,
                   r.starts_at, r.ends_at, r.period_days, r.price_micros, r.limits_json
            from usage_revision r
            join usage_allocation a on a.revision_id = r.id
            where a.account_id = ?
            order by r.starts_at desc, r.id
            """,
            (row, index) ->
                new Revision(
                    row.getObject("id", UUID.class),
                    row.getObject("agreement_id", UUID.class),
                    row.getObject("payer_id", UUID.class),
                    Plan.valueOf(row.getString("plan_kind")),
                    State.valueOf(row.getString("state")),
                    row.getTimestamp("starts_at").toInstant(),
                    row.getTimestamp("ends_at").toInstant(),
                    row.getInt("period_days"),
                    row.getLong("price_micros"),
                    row.getString("limits_json")
                ),
            accountId
        );
    }

    /** Locks the usage guard for the transaction. @return whether an operator stopped all usage */
    boolean lockGuard() {
        return Boolean.TRUE.equals(
            jdbc.queryForObject(
                "select stopped from usage_guard where id=1 for update",
                Boolean.class
            )
        );
    }

    void setStopped(boolean stopped) {
        jdbc.update("update usage_guard set stopped=? where id=1", stopped);
    }

    boolean hasAllocation(UUID account) {
        return exists("select count(*) from usage_allocation where account_id=?", account);
    }

    boolean hasRevision(UUID revision) {
        return exists("select count(*) from usage_revision where id=?", revision);
    }

    /** Whether the agreement has another payer or a revision that ends after the given start. */
    boolean contradicts(UUID agreement, UUID payer, Instant start) {
        return exists(
            "select count(*) from usage_revision where agreement_id=? and (payer_id<>? or ends_at>?)",
            agreement,
            payer,
            Timestamp.from(start)
        );
    }

    boolean isActive(UUID account) {
        return exists(
            "select count(*) from accounts where id=? and status=?",
            account,
            AccountStatus.ACTIVE.name()
        );
    }

    private boolean exists(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args) > 0;
    }

    long countAccounts(Collection<UUID> accounts) {
        return named.queryForObject(
            "select count(*) from accounts where id in (:accounts)",
            Map.of("accounts", accounts),
            Long.class
        );
    }

    Set<UUID> activeAccounts(Set<UUID> accounts) {
        return Set.copyOf(
            named.queryForList(
                "select id from accounts where id in (:accounts) and status=:active",
                Map.of("accounts", accounts, "active", AccountStatus.ACTIVE.name()),
                UUID.class
            )
        );
    }

    /** @return the end of every revision that overlaps the interval for one of the accounts */
    Map<UUID, Timestamp> overlapping(Collection<UUID> accounts, Instant start, Instant end) {
        Map<UUID, Timestamp> overlaps = new HashMap<>();
        named.query(
            """
            select distinct r.id,r.ends_at from usage_revision r join usage_allocation a on r.id=a.revision_id
            where a.account_id in (:accounts) and r.starts_at<:end and r.ends_at>:start
            """,
            Map.of(
                "accounts",
                accounts,
                "end",
                Timestamp.from(end),
                "start",
                Timestamp.from(start)
            ),
            row -> {
                overlaps.put(row.getObject(1, UUID.class), row.getTimestamp(2));
            }
        );
        return overlaps;
    }

    List<UUID> entitledAccounts(Set<UUID> revisions) {
        return named.queryForList(
            "select distinct account_id from usage_allocation where revision_id in (:revisions)",
            Map.of("revisions", revisions),
            UUID.class
        );
    }

    /** @return how many of the revisions had started and now end at the given time */
    int endRevisions(Set<UUID> revisions, Instant start) {
        return named.update(
            "update usage_revision set ends_at=:start where id in (:revisions) and starts_at<:start",
            Map.of("start", Timestamp.from(start), "revisions", revisions)
        );
    }

    void insert(Agreement a) {
        var p = a.plan();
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
        jdbc.batchUpdate(
            "insert into usage_allocation values (?,?)",
            a
                .accounts()
                .stream()
                .map(account -> new Object[] { account.id(), p.id() })
                .toList()
        );
    }

    Allocation at(UUID account, Instant now) {
        return jdbc
            .query(
                """
                select r.* from usage_revision r join usage_allocation a on a.revision_id=r.id
                where a.account_id=? and r.starts_at<=? order by r.starts_at desc limit 1
                """,
                (row, index) -> allocation(row),
                account,
                Timestamp.from(now)
            )
            .stream()
            .findFirst()
            .orElse(null);
    }

    /** The newest allocation that has started, for every account that has one. */
    Map<UUID, Allocation> at(Set<UUID> accounts, Instant now) {
        Map<UUID, Allocation> newest = new HashMap<>();
        if (accounts.isEmpty()) {
            return newest;
        }
        named.query(
            """
            select a.account_id,r.* from usage_revision r join usage_allocation a on a.revision_id=r.id
            where a.account_id in (:accounts) and r.starts_at<=:now
            and not exists(select 1 from usage_revision later
                join usage_allocation other on other.revision_id=later.id
                where other.account_id=a.account_id and later.starts_at<=:now and later.starts_at>r.starts_at)
            """,
            Map.of("accounts", accounts, "now", Timestamp.from(now)),
            row -> {
                newest.putIfAbsent(row.getObject("account_id", UUID.class), allocation(row));
            }
        );
        return newest;
    }

    private Allocation allocation(ResultSet row) throws SQLException {
        return new Allocation(
            row.getObject("agreement_id", UUID.class),
            row.getObject("id", UUID.class),
            Plan.valueOf(row.getString("plan_kind")),
            State.valueOf(row.getString("state")),
            row.getTimestamp("starts_at").toInstant(),
            row.getTimestamp("ends_at").toInstant(),
            row.getInt("period_days"),
            decode(row.getString("limits_json"))
        );
    }

    void audit(List<AuditEntry> entries) {
        jdbc.batchUpdate(
            "insert into usage_audit values (?,?,?,?,?,?)",
            entries
                .stream()
                .map(entry -> new Object[] {
                    UUID.randomUUID(),
                    entry.actor(),
                    entry.action().name(),
                    entry.subject(),
                    entry.at(),
                    entry.priorEnd(),
                })
                .toList()
        );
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
}
