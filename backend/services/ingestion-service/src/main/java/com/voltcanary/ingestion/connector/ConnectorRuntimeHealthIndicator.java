package com.voltcanary.ingestion.connector;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

@Component("connectorRuntimeHealth")
@RequiredArgsConstructor
public class ConnectorRuntimeHealthIndicator implements HealthIndicator {

    private final ConnectorHealthManager healthManager;

    @Override
    public Health health() {
        List<ConnectorHealthSnapshot> snapshots = healthManager.snapshots();
        boolean failed = snapshots
            .stream()
            .anyMatch(snapshot -> snapshot.state() == ConnectorRuntimeState.FAILED);
        boolean degraded = snapshots
            .stream()
            .anyMatch(
                snapshot ->
                    snapshot.state() == ConnectorRuntimeState.DEGRADED ||
                    snapshot.state() == ConnectorRuntimeState.LEASE_LOST
            );
        return status(failed, degraded)
            .withDetail("sources", snapshots.size())
            .withDetail("states", snapshots)
            .build();
    }

    private static Health.Builder status(boolean failed, boolean degraded) {
        if (failed) {
            return Health.down();
        }
        return degraded ? Health.status("DEGRADED") : Health.up();
    }
}
