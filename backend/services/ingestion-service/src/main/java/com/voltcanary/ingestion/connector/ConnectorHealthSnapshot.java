package com.voltcanary.ingestion.connector;

import com.voltcanary.common.events.telemetry.ObservationClock;
import com.voltcanary.ingestion.adapter.api.AdapterFailure;
import java.time.Instant;

public record ConnectorHealthSnapshot(
    String sourceId,
    ConnectorRuntimeState state,
    int consecutiveFailures,
    Instant lastSuccessAt,
    Instant lastFailureAt,
    Instant nextAttemptAt,
    AdapterFailure.Code failureCode,
    Instant lastReceiptAt,
    ObservationClock lastReceiptClock
) {}
