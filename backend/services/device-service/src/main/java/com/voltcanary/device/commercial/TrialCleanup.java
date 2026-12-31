package com.voltcanary.device.commercial;

import com.voltcanary.common.web.Commercial.Plan;
import com.voltcanary.device.service.DeviceDeletionService;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TrialCleanup {

    private final Agreements agreements;
    private final DeviceDeletionService deletions;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Transactional
    public java.util.List<com.voltcanary.common.web.Commercial.Retention> retention() {
        var now = clock.instant();
        var candidates = jdbc.query(
            """
            select u.account_id,u.device_id,o.revision_id from usage_device u
            join devices d on d.id=u.device_id and d.account_id=u.account_id
            join usage_operation o on o.account_id=u.account_id and o.operation_id=u.operation_id
            join usage_revision r on r.id=o.revision_id
            where u.temporary_demo and d.deleted_at is null and r.ends_at>? and r.plan_kind=?
            and not exists(select 1 from data_sources s where s.device_id=d.id and s.source_type<>?)
            """,
            (r, i) ->
                new Demo(
                    r.getObject(1, UUID.class),
                    r.getObject(2, UUID.class),
                    r.getObject(3, UUID.class)
                ),
            java.sql.Timestamp.from(now),
            Plan.TRIAL.name(),
            com.voltcanary.common.events.device.DataSourceType.SIMULATOR.name()
        );
        var result = new java.util.ArrayList<com.voltcanary.common.web.Commercial.Retention>();
        var allocations = agreements.at(accounts(candidates), now);
        for (var demo : candidates) {
            var current = allocations.get(demo.account());
            if (current != null && current.revision().equals(demo.revision())) {
                var meter = com.voltcanary.common.web.Commercial.Meter.RETENTION_DAYS;
                var days = Math.min(current.limits().get(meter), policy.getGlobal().get(meter));
                result.add(
                    new com.voltcanary.common.web.Commercial.Retention(
                        demo.account(),
                        demo.device(),
                        now.minus(java.time.Duration.ofDays(days))
                    )
                );
            }
        }
        return result;
    }

    private final CommercialPolicy policy;

    private record Demo(UUID account, UUID device, UUID revision) {}

    private static Set<UUID> accounts(List<Demo> demos) {
        return demos.stream().map(Demo::account).collect(Collectors.toSet());
    }

    @Transactional
    @Scheduled(
        initialDelayString = "${app.commercial.cleanup-ms:60000}",
        fixedDelayString = "${app.commercial.cleanup-ms:60000}"
    )
    public void sweep() {
        agreements.lock();
        var now = clock.instant();
        var expired = jdbc.query(
            """
            select u.account_id,u.device_id,o.revision_id from usage_device u
            join devices d on d.id=u.device_id and d.account_id=u.account_id
            join usage_operation o on o.account_id=u.account_id and o.operation_id=u.operation_id
            join usage_revision r on r.id=o.revision_id
            where u.temporary_demo and d.deleted_at is null and r.ends_at<=? and r.plan_kind=?
            order by d.id
            """,
            (r, i) ->
                new Demo(
                    r.getObject(1, UUID.class),
                    r.getObject(2, UUID.class),
                    r.getObject(3, UUID.class)
                ),
            java.sql.Timestamp.from(now),
            Plan.TRIAL.name()
        );
        // The usage guard is held, so the allocations stay the same during the sweep.
        var allocations = agreements.at(accounts(expired), now);
        for (var demo : expired) {
            var current = allocations.get(demo.account());
            if (
                current == null ||
                !current.revision().equals(demo.revision()) ||
                now.isBefore(current.until())
            ) continue;
            if (deletions.retireDemo(demo.account(), demo.device(), Agreements.SYSTEM)) {
                agreements.audit(
                    Agreements.SYSTEM,
                    Agreements.Change.DEMO_REMOVED,
                    demo.device(),
                    null
                );
            }
        }
    }
}
