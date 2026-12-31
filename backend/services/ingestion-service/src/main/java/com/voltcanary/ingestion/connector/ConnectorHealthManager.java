package com.voltcanary.ingestion.connector;

import com.voltcanary.common.events.telemetry.ObservationClock;
import com.voltcanary.ingestion.adapter.api.AdapterFailure;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class ConnectorHealthManager {

    private final Map<String, ConnectorHealthSnapshot> snapshots = new ConcurrentHashMap<>();

    public void starting(String sourceId) {
        update(sourceId, ConnectorRuntimeState.STARTING, 0, null, null, null, null);
    }

    public void received(String sourceId, Instant receivedAt, ObservationClock clock) {
        snapshots.computeIfPresent(sourceId, (ignored, previous) -> {
            if (previous.lastReceiptAt() != null && previous.lastReceiptAt().isAfter(receivedAt)) {
                return previous;
            }
            return new ConnectorHealthSnapshot(
                sourceId,
                previous.state(),
                previous.consecutiveFailures(),
                previous.lastSuccessAt(),
                previous.lastFailureAt(),
                previous.nextAttemptAt(),
                previous.failureCode(),
                receivedAt,
                clock
            );
        });
    }

    public void running(String sourceId, Instant now) {
        update(sourceId, ConnectorRuntimeState.RUNNING, 0, now, null, null, null);
    }

    public void degraded(
        String sourceId,
        int failures,
        Instant lastFailureAt,
        Instant nextAttemptAt,
        AdapterFailure.Code failureCode
    ) {
        update(
            sourceId,
            ConnectorRuntimeState.DEGRADED,
            failures,
            null,
            lastFailureAt,
            nextAttemptAt,
            failureCode
        );
    }

    public void failed(
        String sourceId,
        int failures,
        Instant lastFailureAt,
        Instant nextAttemptAt,
        AdapterFailure.Code failureCode
    ) {
        update(
            sourceId,
            ConnectorRuntimeState.FAILED,
            failures,
            null,
            lastFailureAt,
            nextAttemptAt,
            failureCode
        );
    }

    public void leaseLost(String sourceId, Instant now) {
        update(sourceId, ConnectorRuntimeState.LEASE_LOST, 0, null, now, null, null);
    }

    public void stopped(String sourceId) {
        update(sourceId, ConnectorRuntimeState.STOPPED, 0, null, null, null, null);
    }

    public ConnectorHealthSnapshot snapshot(String sourceId) {
        return snapshots.get(sourceId);
    }

    public List<ConnectorHealthSnapshot> snapshots() {
        return List.copyOf(snapshots.values());
    }

    private void update(
        String sourceId,
        ConnectorRuntimeState state,
        int failures,
        Instant lastSuccessAt,
        Instant lastFailureAt,
        Instant nextAttemptAt,
        AdapterFailure.Code failureCode
    ) {
        snapshots.compute(sourceId, (ignored, current) -> {
            ConnectorHealthSnapshot previous =
                state == ConnectorRuntimeState.STARTING ? null : current;
            return new ConnectorHealthSnapshot(
                sourceId,
                state,
                failures,
                lastSuccessAt == null && previous != null
                    ? previous.lastSuccessAt()
                    : lastSuccessAt,
                lastFailureAt == null && previous != null
                    ? previous.lastFailureAt()
                    : lastFailureAt,
                nextAttemptAt,
                failureCode,
                previous == null ? null : previous.lastReceiptAt(),
                previous == null ? null : previous.lastReceiptClock()
            );
        });
    }
}
