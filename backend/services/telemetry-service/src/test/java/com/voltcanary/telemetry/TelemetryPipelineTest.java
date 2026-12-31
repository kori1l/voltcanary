package com.voltcanary.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.voltcanary.common.events.telemetry.TelemetryReceivedEvent;
import com.voltcanary.telemetry.producer.TelemetryDeadLetterPublisher;
import com.voltcanary.telemetry.producer.TelemetryValidatedPublisher;
import com.voltcanary.telemetry.service.TelemetryEventProcessor;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@AutoConfigureTestRestTemplate
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "spring.datasource.url=jdbc:h2:mem:telemetry-pipeline-test;DB_CLOSE_DELAY=-1",
        "app.kafka.consume-enabled=false",
        "app.kafka.publish-enabled=false",
        "app.telemetry.authorization.enabled=false",
        "app.telemetry.validation.redis-rate-limit-enabled=false",
        "app.telemetry.reconciliation.enabled=false",
        "app.telemetry.validation.max-past-age=30d",
        "management.health.redis.enabled=false",
        "spring.kafka.bootstrap-servers=127.0.0.1:1",
    }
)
class TelemetryPipelineTest extends SignedUserTest {

    @org.junit.jupiter.api.BeforeEach
    void authenticateUserReads() {
        restTemplate.getRestTemplate().setInterceptors(
            java.util.List.of((request, body, execution) -> {
                if (request.getURI().getPath().startsWith("/telemetry/")) {
                    request
                        .getHeaders()
                        .setBearerAuth(
                            com.voltcanary.common.test.SignedUserTokens.create(
                                java.util.UUID.fromString("11111111-1111-1111-1111-111111111111"),
                                "actor@example.invalid",
                                "USER"
                            )
                        );
                }
                return execution.execute(request, body);
            })
        );
    }

    @Autowired
    private TelemetryEventProcessor telemetryEventProcessor;

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private TelemetryValidatedPublisher telemetryValidatedPublisher;

    @MockitoBean
    private TelemetryDeadLetterPublisher telemetryDeadLetterPublisher;

    @Autowired
    private com.voltcanary.telemetry.service.DeviceHistoryDeletion historyDeletion;

    @Autowired
    private com.voltcanary.telemetry.repository.TelemetryMeasurementRepository measurements;

    @Test
    void latestMetricHttpReadRetainsItsOwnOlderTimestampAndRejectsConflictingTies() {
        UUID device = UUID.randomUUID();
        Instant observed = Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(120);
        measurements.insertAll(
            UUID.randomUUID(),
            java.util.List.of(
                new com.voltcanary.telemetry.domain.TelemetryMeasurement(
                    device,
                    "power-source",
                    observed,
                    "activePowerW",
                    0,
                    "W",
                    com.voltcanary.telemetry.domain.QualityFlag.OK,
                    observed,
                    observed
                ),
                new com.voltcanary.telemetry.domain.TelemetryMeasurement(
                    device,
                    "voltage-source",
                    observed.plusSeconds(60),
                    "voltageV",
                    230,
                    "V",
                    com.voltcanary.telemetry.domain.QualityFlag.OK,
                    observed,
                    observed
                )
            )
        );
        var latest = restTemplate.getForEntity(
            "/telemetry/devices/{device}/latest?metric=activePowerW",
            com.voltcanary.telemetry.dto.TelemetryLatestResponse.class,
            device
        );
        assertThat(latest.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(latest.getBody().timestamp()).isEqualTo(observed);
        assertThat(latest.getBody().readings()).containsExactlyEntriesOf(
            Map.of("activePowerW", 0.0)
        );
        var deviceLatest = restTemplate.getForEntity(
            "/telemetry/devices/{device}/latest",
            com.voltcanary.telemetry.dto.TelemetryLatestResponse.class,
            device
        );
        assertThat(deviceLatest.getBody().timestamp()).isEqualTo(observed.plusSeconds(60));
        assertThat(
            restTemplate
                .getForEntity(
                    "/telemetry/devices/{device}/latest?metric=not_a_metric",
                    String.class,
                    device
                )
                .getStatusCode()
        ).isEqualTo(HttpStatus.NOT_FOUND);
        measurements.insertAll(
            UUID.randomUUID(),
            java.util.List.of(
                new com.voltcanary.telemetry.domain.TelemetryMeasurement(
                    device,
                    "conflicting-source",
                    observed,
                    "activePowerW",
                    10,
                    "W",
                    com.voltcanary.telemetry.domain.QualityFlag.OK,
                    observed,
                    observed
                )
            )
        );
        assertThat(
            restTemplate
                .getForEntity(
                    "/telemetry/devices/{device}/latest?metric=activePowerW",
                    String.class,
                    device
                )
                .getStatusCode()
        ).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void deletingHistoryPurgesRowsAndFencesLateAndReplayedEvents() {
        UUID device = UUID.randomUUID();
        var first = event(device, "delete-source", recentTimestamp(300));
        assertThat(telemetryEventProcessor.process(first)).isPositive();
        historyDeletion.close(device, true);
        assertThat(
            jdbcTemplate.queryForObject(
                "select count(*) from telemetry.measurements where device_id=?",
                Long.class,
                device
            )
        ).isZero();
        assertThat(telemetryEventProcessor.process(first)).isZero();
        assertThat(
            telemetryEventProcessor.process(event(device, "delete-source", recentTimestamp(30)))
        ).isZero();
        historyDeletion.close(device, true);
        assertThat(
            jdbcTemplate.queryForObject(
                "select count(*) from telemetry_readings where device_id=?",
                Long.class,
                device
            )
        ).isZero();
    }

    @Test
    void keepingHistoryStillFencesNewMeasurements() {
        UUID device = UUID.randomUUID();
        telemetryEventProcessor.process(event(device, "keep-source", recentTimestamp(300)));
        historyDeletion.close(device, false);
        assertThat(
            telemetryEventProcessor.process(event(device, "keep-source", recentTimestamp(30)))
        ).isZero();
        assertThat(
            jdbcTemplate.queryForObject(
                "select count(*) from telemetry.measurements where device_id=?",
                Long.class,
                device
            )
        ).isPositive();
    }

    @Test
    void consumesEventSavesReadingsAndExposesLatestAndChartPoints() {
        UUID deviceId = UUID.randomUUID();
        Instant timestamp = recentTimestamp(300);
        Instant from = timestamp.minusSeconds(1800);
        Instant to = timestamp.plusSeconds(1800);

        int inserted = telemetryEventProcessor.process(event(deviceId, "plug-001", timestamp));

        assertThat(inserted).isEqualTo(5);
        Long rowCount = jdbcTemplate.queryForObject(
            "select count(*) from telemetry.measurements where device_id = ?",
            Long.class,
            deviceId
        );
        assertThat(rowCount).isEqualTo(5);
        verify(telemetryValidatedPublisher).publish(any(), any());

        ResponseEntity<String> latest = restTemplate.getForEntity(
            "/telemetry/devices/{deviceId}/latest",
            String.class,
            deviceId
        );
        assertThat(latest.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(latest.getBody()).contains("\"activePowerW\":840.2");
        assertThat(latest.getBody()).contains("\"timestamp\":\"" + timestamp + "\"");

        ResponseEntity<String> chart = restTemplate.getForEntity(
            "/telemetry/devices/{deviceId}/readings?metric=activePowerW&from={from}&to={to}",
            String.class,
            deviceId,
            from,
            to
        );
        assertThat(chart.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(chart.getBody()).contains("\"metric\":\"activePowerW\"");
        assertThat(chart.getBody()).contains("\"value\":840.2");

        ResponseEntity<String> aggregatedChart = restTemplate.getForEntity(
            "/telemetry/devices/{deviceId}/readings?metric=activePowerW&from={from}&to={to}&interval=1m",
            String.class,
            deviceId,
            from,
            to
        );
        assertThat(aggregatedChart.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(aggregatedChart.getBody()).contains("\"metric\":\"activePowerW\"");

        ResponseEntity<String> metrics = restTemplate.getForEntity(
            "/telemetry/devices/{deviceId}/metrics",
            String.class,
            deviceId
        );
        assertThat(metrics.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(metrics.getBody()).contains("\"name\":\"activePowerW\"");
        assertThat(metrics.getBody()).contains("\"unit\":\"W\"");

        ResponseEntity<String> export = restTemplate.getForEntity(
            "/telemetry/devices/{deviceId}/readings/export?metric=activePowerW&from={from}&to={to}&limit=1",
            String.class,
            deviceId,
            from,
            to
        );
        assertThat(export.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(export.getBody()).contains("\"points\"");
        assertThat(export.getBody()).contains("\"value\":840.2");
    }

    @Test
    void rejectsChartQueryRangeAboveConfiguredLimit() {
        UUID deviceId = UUID.randomUUID();

        ResponseEntity<String> chart = restTemplate.getForEntity(
            "/telemetry/devices/{deviceId}/readings?metric=activePowerW&from=2026-01-01T00:00:00Z&to=2026-05-12T13:00:00Z",
            String.class,
            deviceId
        );

        assertThat(chart.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void duplicateEventDoesNotCreateDuplicateRows() {
        UUID deviceId = UUID.randomUUID();
        Instant timestamp = recentTimestamp(240);
        TelemetryReceivedEvent event = event(deviceId, "plug-001", timestamp);

        int firstInsert = telemetryEventProcessor.process(event);
        int duplicateInsert = telemetryEventProcessor.process(event);

        assertThat(firstInsert).isEqualTo(5);
        assertThat(duplicateInsert).isZero();
        Long rowCount = jdbcTemplate.queryForObject(
            "select count(*) from telemetry.measurements where device_id = ?",
            Long.class,
            deviceId
        );
        assertThat(rowCount).isEqualTo(5);
        verify(telemetryValidatedPublisher, times(1)).publish(any(), any());
        Long readingCount = jdbcTemplate.queryForObject(
            "select count(*) from telemetry_readings where device_id = ?",
            Long.class,
            deviceId
        );
        assertThat(readingCount).isEqualTo(1);
        Long processedCount = jdbcTemplate.queryForObject(
            "select count(*) from processed_events where source_name = 'telemetry.raw.v1' and event_id = ?",
            Long.class,
            event.eventId()
        );
        assertThat(processedCount).isEqualTo(1);
    }

    @Test
    void invalidMetricsArePersistedAsQualityAndSentToDlq() {
        UUID deviceId = UUID.randomUUID();
        TelemetryReceivedEvent event = new TelemetryReceivedEvent(
            UUID.randomUUID(),
            deviceId,
            "plug-001",
            recentTimestamp(180),
            Map.of("voltageV", 5000.0, "relayState", "ON"),
            Instant.now()
        );

        int inserted = telemetryEventProcessor.process(event);

        assertThat(inserted).isZero();
        Long rowCount = jdbcTemplate.queryForObject(
            "select count(*) from telemetry.measurements where device_id = ?",
            Long.class,
            deviceId
        );
        assertThat(rowCount).isZero();
        verify(telemetryDeadLetterPublisher).publish(any(), any(), any());

        ResponseEntity<String> quality = restTemplate.getForEntity(
            "/telemetry/devices/{deviceId}/quality",
            String.class,
            deviceId
        );
        assertThat(quality.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(quality.getBody()).contains("OUT_OF_RANGE");
        assertThat(quality.getBody()).contains("INVALID_VALUE");
    }

    @Test
    void partiallyInvalidMetricsStillPersistValidMeasurements() {
        UUID deviceId = UUID.randomUUID();
        TelemetryReceivedEvent event = new TelemetryReceivedEvent(
            UUID.randomUUID(),
            deviceId,
            "plug-001",
            recentTimestamp(120),
            Map.of("activePowerW", 120.0, "voltageV", 230.0, "relayState", "ON"),
            Instant.now()
        );

        int inserted = telemetryEventProcessor.process(event);

        assertThat(inserted).isEqualTo(2);
        Long rowCount = jdbcTemplate.queryForObject(
            "select count(*) from telemetry.measurements where device_id = ?",
            Long.class,
            deviceId
        );
        assertThat(rowCount).isEqualTo(2);
        verify(telemetryValidatedPublisher).publish(any(), any());

        ResponseEntity<String> quality = restTemplate.getForEntity(
            "/telemetry/devices/{deviceId}/quality",
            String.class,
            deviceId
        );
        assertThat(quality.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(quality.getBody()).contains("INVALID_VALUE");
    }

    @Test
    void outOfOrderEventIsAcceptedAndFlagged() {
        UUID deviceId = UUID.randomUUID();
        Instant latest = recentTimestamp(60);
        telemetryEventProcessor.process(event(deviceId, "plug-001", latest));

        int inserted = telemetryEventProcessor.process(
            event(deviceId, "plug-001", latest.minusSeconds(60))
        );

        assertThat(inserted).isEqualTo(5);
        ResponseEntity<String> quality = restTemplate.getForEntity(
            "/telemetry/devices/{deviceId}/quality",
            String.class,
            deviceId
        );
        assertThat(quality.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(quality.getBody()).contains("OUT_OF_ORDER");
    }

    @Test
    void backfillSourceCanPersistHistoricalTelemetryWithoutRealtimePublish() {
        UUID deviceId = UUID.randomUUID();
        Instant recordedAt = Instant.parse("2026-01-12T12:30:00Z");

        int inserted = telemetryEventProcessor.process(
            event(deviceId, "backfill-csv-001", recordedAt)
        );

        assertThat(inserted).isEqualTo(5);
        Long rowCount = jdbcTemplate.queryForObject(
            "select count(*) from telemetry.measurements where device_id = ? and received_at is not null",
            Long.class,
            deviceId
        );
        assertThat(rowCount).isEqualTo(5);
        verify(telemetryValidatedPublisher, never()).publish(any(), any());

        ResponseEntity<String> quality = restTemplate.getForEntity(
            "/telemetry/devices/{deviceId}/quality",
            String.class,
            deviceId
        );
        assertThat(quality.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(quality.getBody()).contains("BACKFILL");
    }

    @Test
    void storedReadingPayloadKeepsOnlySupportedTelemetryMetrics() {
        UUID deviceId = UUID.randomUUID();
        telemetryEventProcessor.process(
            new TelemetryReceivedEvent(
                UUID.randomUUID(),
                deviceId,
                "plug-001",
                recentTimestamp(30),
                Map.of("activePowerW", 840.2, "vendorSecret", "do-not-store"),
                Instant.now()
            )
        );

        String metricsJson = jdbcTemplate.queryForObject(
            "select metrics_json from telemetry_readings where device_id = ?",
            String.class,
            deviceId
        );
        assertThat(metricsJson).contains("activePowerW");
        assertThat(metricsJson).doesNotContain("vendorSecret");
    }

    @Test
    void latestSelectsNewestSourceTimestampAndPreservesEmptyDeviceResponse() {
        UUID device = UUID.randomUUID();
        var empty = restTemplate.getForEntity(
            "/telemetry/devices/{deviceId}/latest",
            String.class,
            device
        );
        assertThat(empty.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        Instant newest = recentTimestamp(30);
        telemetryEventProcessor.process(event(device, "source-new", newest));
        telemetryEventProcessor.process(event(device, "source-old", newest.minusSeconds(60)));
        telemetryEventProcessor.process(
            event(UUID.randomUUID(), "other-device", newest.plusSeconds(10))
        );
        var latest = restTemplate.getForEntity(
            "/telemetry/devices/{deviceId}/latest",
            com.voltcanary.telemetry.dto.TelemetryLatestResponse.class,
            device
        );
        assertThat(latest.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(latest.getBody().timestamp()).isEqualTo(newest);
        assertThat(latest.getBody().readings()).hasSize(5).containsEntry("activePowerW", 840.2);
    }

    private TelemetryReceivedEvent event(UUID deviceId, String sourceId, Instant timestamp) {
        return new TelemetryReceivedEvent(
            UUID.randomUUID(),
            deviceId,
            sourceId,
            timestamp,
            Map.of(
                "activePowerW",
                840.2,
                "voltageV",
                230.1,
                "currentA",
                3.65,
                "energyWh",
                12450.7,
                "rssi",
                -61
            ),
            Instant.now()
        );
    }

    private Instant recentTimestamp(long secondsAgo) {
        return Instant.now().minusSeconds(secondsAgo).truncatedTo(ChronoUnit.MICROS);
    }
}
