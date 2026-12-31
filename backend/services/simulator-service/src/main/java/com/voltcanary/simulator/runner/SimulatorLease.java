package com.voltcanary.simulator.runner;

import com.voltcanary.simulator.domain.SimulationRun;
import com.voltcanary.simulator.yaml.SimulationConfigModel;
import java.lang.management.ManagementFactory;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** The lease that says which replica runs a simulation, and until when. */
@Component
@RequiredArgsConstructor
class SimulatorLease {

    private static final Duration MIN_LEASE = Duration.ofMinutes(5);
    private static final Duration LEASE_GRACE = Duration.ofSeconds(30);
    private static final int INTERVALS_PER_LEASE = 2;
    private static final long MIN_INTERVAL_SECONDS = 1;

    private final Clock clock;
    private final String owner =
        ManagementFactory.getRuntimeMXBean().getName() + ":" + UUID.randomUUID();

    String owner() {
        return owner;
    }

    boolean heldFor(SimulationRun run) {
        return owner.equals(run.getLeaseOwner());
    }

    Instant until(SimulationConfigModel model) {
        Duration lease = Duration.ofSeconds(
            Math.max(MIN_INTERVAL_SECONDS, model.interval().toSeconds())
        )
            .multipliedBy(INTERVALS_PER_LEASE)
            .plus(LEASE_GRACE);
        return clock.instant().plus(lease.compareTo(MIN_LEASE) > 0 ? lease : MIN_LEASE);
    }
}
