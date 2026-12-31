package com.voltcanary.device.commercial;

import com.voltcanary.common.web.Commercial.Decision;
import com.voltcanary.common.web.Commercial.Meter;
import com.voltcanary.common.web.Commercial.Reason;
import com.voltcanary.common.web.Commercial.Recovery;
import com.voltcanary.device.commercial.Agreements.Allocation;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** All reads run inside the same transaction as the usage guard. */
@Component
@RequiredArgsConstructor
class UsageBalances {

    private final CommercialPolicy policy;
    private final UsageCounterRepository counters;

    record Balance(long pool, long global, Instant reset) {
        long left() {
            return Math.max(0, Math.min(pool, global));
        }

        Decision check(Meter meter, long requested) {
            if (requested <= left()) {
                return new Decision(
                    Reason.AVAILABLE,
                    Recovery.CONTINUE,
                    meter,
                    left() - requested,
                    reset
                );
            }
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
        if (rate(meter)) {
            reset = now.truncatedTo(ChronoUnit.SECONDS).plusSeconds(1);
        } else if (
            meter == Meter.DEVICE || meter == Meter.SIMULATOR || meter == Meter.CONCURRENCY
        ) {
            reset = null;
        }
        long poolLeft = pool - used(a, meter, now);
        long globalLeft = global - used(null, meter, now);
        if (reset != null && !rate(meter) && globalLeft < poolLeft) {
            reset = now.truncatedTo(ChronoUnit.DAYS).plus(1, ChronoUnit.DAYS);
        }
        return new Balance(poolLeft, globalLeft, reset);
    }

    boolean rate(Meter meter) {
        return meter == Meter.INGRESS || meter == Meter.OUTBOUND;
    }

    long used(Allocation a, Meter meter, Instant now) {
        UUID agreement = a == null ? null : a.agreement();
        return switch (meter) {
            case INGRESS, OUTBOUND -> counters.rate(agreement, meter, now);
            case RETENTION_DAYS, SIMULATOR_SECONDS -> 0;
            case DEVICE -> counters.devices(agreement, now);
            case CONCURRENCY -> counters.running(agreement, Meter.PROVIDER, now);
            case SIMULATOR -> counters.running(agreement, Meter.SIMULATOR, now);
            default -> counters.spent(
                agreement,
                meter,
                a == null ? now.truncatedTo(ChronoUnit.DAYS) : a.period(now).start()
            );
        };
    }
}
