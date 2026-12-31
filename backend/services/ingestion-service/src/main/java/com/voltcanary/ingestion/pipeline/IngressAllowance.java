package com.voltcanary.ingestion.pipeline;

import com.voltcanary.common.web.Commercial;
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.common.web.UsageDenied;
import com.voltcanary.ingestion.abuse.IngestionRateLimiter;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.source.ResolvedSource;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Asks whether the account may store the reading. Live readings survive a short outage. */
@Component
@RequiredArgsConstructor
class IngressAllowance {

    private final CommercialClient commercial;
    private final IngestionRateLimiter rateLimiter;
    private final MeterRegistry meters;

    void require(ResolvedSource source, IncomingTelemetryMessage reading, UUID eventId) {
        Commercial.Permit permit;
        try {
            permit = commercial.require(
                Commercial.Request.one(source.accountId(), eventId, Commercial.Meter.INGRESS)
            );
        } catch (UsageDenied denied) {
            if (
                denied.decision().reason() != Commercial.Reason.UNAVAILABLE ||
                !rateLimiter.continueLive(reading, source)
            ) {
                throw denied;
            }
            meters.counter("voltcanary.ingestion.commercial.fallback").increment();
            return;
        }
        if (
            permit != null &&
            permit.oldestReading() != null &&
            reading.occurredAt().isBefore(permit.oldestReading())
        ) {
            throw new UsageDenied(
                new Commercial.Decision(
                    Commercial.Reason.EXHAUSTED,
                    Commercial.Recovery.CONTACT_OPERATOR,
                    Commercial.Meter.RETENTION_DAYS,
                    0,
                    null
                )
            );
        }
    }
}
