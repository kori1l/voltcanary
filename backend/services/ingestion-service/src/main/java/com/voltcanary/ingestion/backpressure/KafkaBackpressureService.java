package com.voltcanary.ingestion.backpressure;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.ingestion.config.IngestionProperties;
import com.voltcanary.ingestion.failure.IngestionFailure;
import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class KafkaBackpressureService {

    private final IngestionProperties properties;
    private final Clock clock;
    private final AtomicReference<Instant> rejectUntil = new AtomicReference<>(Instant.EPOCH);

    public void check() {
        if (!properties.isBackpressureEnabled()) {
            return;
        }
        if (clock.instant().isBefore(rejectUntil.get())) {
            throw new ApplicationFailure(
                IngestionFailure.BROKER_UNAVAILABLE,
                "Telemetry broker is under backpressure; retry later"
            );
        }
    }

    public void markPublishFailure() {
        if (properties.isBackpressureEnabled()) {
            rejectUntil.set(clock.instant().plus(properties.getBackpressureCooldown()));
        }
    }

    public void markPublishSuccess() {
        rejectUntil.set(Instant.EPOCH);
    }
}
