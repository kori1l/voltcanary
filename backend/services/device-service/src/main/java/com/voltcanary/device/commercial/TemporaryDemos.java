package com.voltcanary.device.commercial;

import com.voltcanary.common.web.Commercial.DemoState;
import com.voltcanary.device.service.DeviceDeletionService;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Owns the expiry of simulator-only devices. A physical source makes the device permanent. */
@Service
@RequiredArgsConstructor
public class TemporaryDemos {

    private final Agreements agreements;
    private final DeviceDeletionService deletions;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Transactional(readOnly = true)
    public DemoState state(UUID account, UUID device) {
        return jdbc
            .query(
                "select demo_expires_at from usage_device where account_id=? and device_id=? and temporary_demo",
                (row, index) -> {
                    var expiry = row.getTimestamp(1);
                    return new DemoState(true, expiry == null ? null : expiry.toInstant());
                },
                account,
                device
            )
            .stream()
            .findFirst()
            .orElse(DemoState.PERMANENT);
    }

    @Transactional
    @Scheduled(
        initialDelayString = "${app.commercial.cleanup-ms:60000}",
        fixedDelayString = "${app.commercial.cleanup-ms:60000}"
    )
    public void sweep() {
        agreements.lock();
        var expired = jdbc.query(
            """
            select u.account_id,u.device_id from usage_device u
            join devices d on d.id=u.device_id and d.account_id=u.account_id
            where u.temporary_demo and u.demo_expires_at<=? and d.deleted_at is null
            order by d.id
            """,
            (row, index) ->
                new Expired(row.getObject(1, UUID.class), row.getObject(2, UUID.class)),
            Timestamp.from(clock.instant())
        );
        for (var demo : expired) {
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

    private record Expired(UUID account, UUID device) {}
}
