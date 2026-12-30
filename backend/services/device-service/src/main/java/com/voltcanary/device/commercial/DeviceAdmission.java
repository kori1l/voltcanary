package com.voltcanary.device.commercial;

import static com.voltcanary.common.web.Commercial.BATCH;
import static com.voltcanary.common.web.Commercial.DEMO;

import com.voltcanary.common.web.Commercial.Meter;
import com.voltcanary.common.web.Commercial.Phase;
import com.voltcanary.common.web.Commercial.Request;
import com.voltcanary.common.web.Commercial.State;
import com.voltcanary.common.web.OrganizationSelection;
import com.voltcanary.common.web.UsageDenied;
import com.voltcanary.device.config.InternalServiceAuth;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class DeviceAdmission {

    private final Agreements agreements;
    private final UsageLedger ledger;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final CommercialPolicy policy;
    private final InternalServiceAuth auth;

    public record Batch(UUID operation, UUID account, boolean demo) {}

    public Batch begin(UUID account, int size) {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            var request = attrs.getRequest();
            var batch = request.getHeader(BATCH);
            var demo = request.getHeader(DEMO);
            if (batch != null || demo != null) {
                auth.require(request.getHeader(OrganizationSelection.AGENT_PROOF));
                if (batch != null) return new Batch(
                    UUID.fromString(batch),
                    account,
                    Boolean.parseBoolean(demo)
                );
                return local(account, size, Boolean.parseBoolean(demo));
            }
        }
        return local(account, size, false);
    }

    public Batch csv(UUID account, UUID actor, int size, String body) {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            var key = attrs.getRequest().getHeader("Idempotency-Key");
            if (key != null) {
                Agreements.check(!key.isBlank());
                var charset = java.nio.charset.StandardCharsets.UTF_8;
                var id = UUID.nameUUIDFromBytes(("csv:" + actor + ":" + key).getBytes(charset));
                String digest;
                try {
                    digest = java.util.HexFormat.of().formatHex(
                        java.security.MessageDigest.getInstance("SHA-256").digest(
                            body.getBytes(charset)
                        )
                    );
                } catch (java.security.NoSuchAlgorithmException failure) {
                    throw new IllegalStateException(failure);
                }
                var permit = ledger.reserve(
                    new Request(account, id, Meter.DEVICE, size, 0, 0, digest)
                );
                if (!permit.decision().allowed()) throw new UsageDenied(permit.decision());
                if (permit.replay() && permit.phase() == Phase.COMMITTED) return null;
                return new Batch(id, account, false);
            }
        }
        return local(account, size, false);
    }

    private Batch local(UUID account, int size, boolean demo) {
        UUID id = UUID.randomUUID();
        var permit = ledger.reserve(
            new Request(account, id, Meter.DEVICE, size, 0, 0, id.toString())
        );
        if (!permit.decision().allowed()) throw new UsageDenied(permit.decision());
        return new Batch(id, account, demo);
    }

    public void consume(Batch batch, UUID device) {
        var stopped = agreements.lock();
        var now = clock.instant();
        var current = agreements.at(batch.account(), now);
        if (
            stopped ||
            current == null ||
            current.state() != State.ACTIVE ||
            !current.until().isAfter(now)
        ) Agreements.conflict();
        if (
            jdbc.update(
                """
                update usage_operation set phase=case when remaining=1 then ? else ? end, remaining=remaining-1
                where account_id=? and operation_id=? and meter=? and phase=? and remaining>0 and deadline>? and revision_id=?
                """,
                Phase.COMMITTED.name(),
                Phase.RESERVED.name(),
                batch.account(),
                batch.operation(),
                Meter.DEVICE.name(),
                Phase.RESERVED.name(),
                Timestamp.from(now),
                current.revision()
            ) != 1
        ) Agreements.conflict();
        jdbc.update(
            """
            insert into usage_device(device_id,account_id,operation_id,temporary_demo,demo_expires_at)
            values(?,?,?,?,?)
            """,
            device,
            batch.account(),
            batch.operation(),
            batch.demo(),
            batch.demo() ? Timestamp.from(now.plus(policy.getDemoLifetime())) : null
        );
    }
}
