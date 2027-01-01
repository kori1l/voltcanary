package com.voltcanary.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.web.Commercial;
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.common.web.UsageDenied;
import com.voltcanary.ingestion.abuse.IngestionRateLimiter;
import com.voltcanary.ingestion.audit.IngestionAuditEvent;
import com.voltcanary.ingestion.audit.IngestionAuditService;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.canonical.IngestionContext;
import com.voltcanary.ingestion.canonical.TelemetryOrigin;
import com.voltcanary.ingestion.failure.IngestionFailure;
import com.voltcanary.ingestion.idempotency.IdempotencyService;
import com.voltcanary.ingestion.kafka.TelemetryEventPublisher;
import com.voltcanary.ingestion.pipeline.IngestionResult;
import com.voltcanary.ingestion.pipeline.TelemetryIngestionPipeline;
import com.voltcanary.ingestion.source.InternalDataSourceResponse;
import com.voltcanary.ingestion.source.SourceRegistryCache;
import com.voltcanary.ingestion.source.SourceRegistryLookup;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** Every end of the pipeline leaves one counter, one audit entry and the right delivery state. */
@SpringBootTest(
    properties = {
        "app.kafka.publish-enabled=true",
        "app.idempotency.redis-enabled=false",
        "app.ingestion.redis-rate-limit-enabled=false",
        "app.ingestion.multi-replica-mode=false",
        "app.ingestion.local-correctness-state-enabled=true",
        "app.ingestion.backpressure-enabled=false",
        "spring.kafka.bootstrap-servers=127.0.0.1:1",
    }
)
class IngestionPipelineOutcomeTest {

    private static final long CONFIG_VERSION = 7;
    private static final String READINGS = "voltcanary.ingestion.readings";

    @Autowired
    private TelemetryIngestionPipeline pipeline;

    @Autowired
    private SourceRegistryCache sources;

    @Autowired
    private IngestionAuditService audit;

    @Autowired
    private MeterRegistry meters;

    @MockitoSpyBean
    private IdempotencyService deliveries;

    @MockitoSpyBean
    private IngestionRateLimiter limiter;

    @MockitoBean
    private CommercialClient commercial;

    @MockitoBean
    private TelemetryEventPublisher publisher;

    @MockitoBean
    private SourceRegistryLookup lookup;

    private final UUID device = UUID.randomUUID();
    private final UUID account = UUID.randomUUID();
    private final String source = "outcome-" + UUID.randomUUID();
    private final Instant readAt = Instant.now().minus(Duration.ofMinutes(1));

    @BeforeEach
    void registerSource() {
        sources.put(
            new InternalDataSourceResponse(
                account,
                device,
                UUID.randomUUID(),
                source,
                "API",
                "REST",
                SourceStatus.ACTIVE,
                source.substring(source.length() - 16),
                "hash",
                Map.of()
            ),
            CONFIG_VERSION
        );
    }

    @Test
    void anAcceptedReadingAndItsRepetitionAreCountedAndAudited() {
        double accepted = count("accepted");
        double duplicates = count("duplicate");

        var first = pipeline.ingest(message(null));

        assertThat(first.outcome()).isEqualTo(IngestionResult.Outcome.ACCEPTED);
        assertThat(count("accepted")).isEqualTo(accepted + 1);
        assertAudit("accepted", "accepted", first.eventId());

        assertThat(pipeline.ingest(message(null)).outcome()).isEqualTo(
            IngestionResult.Outcome.DUPLICATE
        );
        assertThat(count("duplicate")).isEqualTo(duplicates + 1);
        assertAudit("duplicate", "duplicate", null);
    }

    @Test
    void aFailedPublicationReleasesTheDeliveryAndIsAuditedTwice() {
        double rejected = count("rejected");
        doThrow(new ApplicationFailure(IngestionFailure.BROKER_UNAVAILABLE, "broker"))
            .when(publisher)
            .publish(any());

        assertThatThrownBy(() -> pipeline.ingest(message(null))).isInstanceOf(
            ApplicationFailure.class
        );

        verify(deliveries).release(any());
        assertThat(count("rejected")).isEqualTo(rejected + 1);
        assertThat(
            audit
                .recent()
                .get(audit.recent().size() - 2)
                .outcome()
        ).isEqualTo("failed_publish");
        assertAudit("rejected", IngestionFailure.BROKER_UNAVAILABLE.name(), null);
    }

    @Test
    void aReadingInFlightIsRefusedWithoutAUsageRequest() {
        doReturn(
            new IdempotencyService.Reservation(
                null,
                null,
                IdempotencyService.Status.IN_FLIGHT,
                null
            )
        )
            .when(deliveries)
            .reserve(any());

        assertFailure(null, IngestionFailure.DELIVERY_IN_PROGRESS);

        verify(commercial, never()).require(any());
    }

    @Test
    void anUnreadableDeliveryStateBecomesAnUnavailableFailure() {
        doThrow(new IdempotencyService.Unavailable(new IllegalStateException("redis")))
            .when(deliveries)
            .reserve(any());

        assertFailure(null, IngestionFailure.DELIVERY_STATE_UNAVAILABLE);

        verify(publisher, never()).publish(any());
    }

    @Test
    void aChangedSourceConfigurationIsRefused() {
        assertFailure(CONFIG_VERSION - 1L, IngestionFailure.SOURCE_CONFIGURATION_CHANGED);

        verify(deliveries, never()).reserve(any());
    }

    @Test
    void liveReadingsContinueWhileTheUsageAuthorityIsUnreachable() {
        doThrow(denied(Commercial.Reason.UNAVAILABLE)).when(commercial).require(any());
        doReturn(true).when(limiter).continueLive(any(), any());

        assertThat(pipeline.ingest(message(null)).outcome()).isEqualTo(
            IngestionResult.Outcome.ACCEPTED
        );

        verify(publisher).publish(any());
        verify(deliveries).complete(any());
    }

    @Test
    void anExhaustedAllowanceIsNotReplacedByTheFallback() {
        doThrow(denied(Commercial.Reason.EXHAUSTED)).when(commercial).require(any());

        assertThatThrownBy(() -> pipeline.ingest(message(null))).isInstanceOf(UsageDenied.class);

        verify(limiter, never()).continueLive(any(), any());
        verify(publisher, never()).publish(any());
        verify(deliveries).release(any());
    }

    @Test
    void aReadingOlderThanTheRetentionIsRefused() {
        var permit = Mockito.mock(Commercial.Permit.class);
        doReturn(readAt.plusSeconds(1)).when(permit).oldestReading();
        doReturn(permit).when(commercial).require(any());

        assertThatThrownBy(() -> pipeline.ingest(message(null))).isInstanceOfSatisfying(
            UsageDenied.class,
            refused ->
                assertThat(refused.decision().meter()).isEqualTo(Commercial.Meter.RETENTION_DAYS)
        );

        verify(publisher, never()).publish(any());
    }

    private void assertFailure(Long adapterVersion, IngestionFailure code) {
        assertThatThrownBy(() -> pipeline.ingest(message(adapterVersion))).isInstanceOfSatisfying(
            ApplicationFailure.class,
            failure -> assertThat(failure.code()).isEqualTo(code)
        );
    }

    private void assertAudit(String outcome, String reason, UUID eventId) {
        IngestionAuditEvent last = audit.recent().getLast();
        assertThat(last.outcome()).isEqualTo(outcome);
        assertThat(last.reason()).isEqualTo(reason);
        assertThat(last.sourceId()).isEqualTo(source);
        assertThat(last.eventId()).isEqualTo(eventId);
    }

    private double count(String outcome) {
        var counter = meters.find(READINGS).tag("outcome", outcome).counter();
        return counter == null ? 0 : counter.count();
    }

    private static UsageDenied denied(Commercial.Reason reason) {
        return new UsageDenied(
            new Commercial.Decision(
                reason,
                Commercial.Recovery.CONTACT_OPERATOR,
                Commercial.Meter.INGRESS,
                0,
                null
            )
        );
    }

    private IncomingTelemetryMessage message(Long adapterVersion) {
        TelemetryOrigin push = TelemetryOrigin.httpPush();
        return new IncomingTelemetryMessage(
            source,
            device,
            null,
            readAt,
            Instant.now(),
            Map.of("activePowerW", 120.5),
            new TelemetryOrigin(
                push.adapterType(),
                push.protocol(),
                push.transport(),
                push.adapterId(),
                push.metadata(),
                push.clock(),
                adapterVersion
            ),
            IngestionContext.empty(),
            false
        );
    }
}
