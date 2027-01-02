package com.voltcanary.alert;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.alert.domain.AlertAnalyticsEventInboxStatus;
import com.voltcanary.alert.domain.AlertEventType;
import com.voltcanary.alert.dto.AlertActionResponse;
import com.voltcanary.alert.dto.AlertPageResponse;
import com.voltcanary.alert.dto.AlertResponse;
import com.voltcanary.alert.dto.AlertSummaryResponse;
import com.voltcanary.alert.repository.AlertAnalyticsEventInboxRepository;
import com.voltcanary.alert.repository.AlertEventRepository;
import com.voltcanary.alert.repository.AlertRepository;
import com.voltcanary.alert.repository.AlertSuppressionRepository;
import com.voltcanary.alert.repository.MaintenanceWindowReadModelRepository;
import com.voltcanary.alert.service.AlertAnalyticsEventInboxService;
import com.voltcanary.alert.service.AlertAnalyticsEventReconciliationService;
import com.voltcanary.alert.service.AlertEscalationService;
import com.voltcanary.alert.service.AlertService;
import com.voltcanary.alert.service.AnalyticsAlertEventHandler;
import com.voltcanary.alert.service.DeviceHistoryDeletion;
import com.voltcanary.alert.service.MaintenanceWindowProjectionService;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.alert.AlertStatus;
import com.voltcanary.common.events.analytics.AnomalyDetectedEvent;
import com.voltcanary.common.events.analytics.RiskScoreChangedEvent;
import com.voltcanary.common.events.device.MaintenanceWindowChangedEvent;
import com.voltcanary.common.events.device.MaintenanceWindowEventType;
import com.voltcanary.common.security.UserRole;
import com.voltcanary.common.test.SignedUserTokens;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

@AutoConfigureTestRestTemplate
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "app.kafka.consume-enabled=false",
        "spring.datasource.url=jdbc:h2:mem:alert-api;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=false",
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=true",
        "app.alert.authorization.enabled=false",
        "app.alert.notifications.worker-enabled=false",
        "app.alert.reconciliation.enabled=false",
        "app.maintenance.reconciliation.enabled=false",
    }
)
class AlertServiceApiTest extends SignedUserTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void anOldInboxAttemptCannotCompleteOrFailANewerSuccessfulAttempt() {
        UUID eventId = UUID.randomUUID();
        var event = new AnomalyDetectedEvent(
            eventId,
            UUID.randomUUID(),
            UUID.randomUUID(),
            "POWER_SPIKE",
            "HIGH",
            80,
            "Claim ownership regression",
            Instant.now()
        );
        var entry = alertAnalyticsEventInboxService.recordReceived(
            "analytics-service",
            eventId,
            "ANOMALY_DETECTED",
            event
        );
        var original = alertAnalyticsEventInboxService.markProcessing(entry.getId());
        assertThat(alertAnalyticsEventInboxService.markProcessing(entry.getId())).isNull();
        jdbc.update(
            "update alert_analytics_event_inbox set processing_started_at=? where id=?",
            Timestamp.from(Instant.now().minusSeconds(86400)),
            entry.getId()
        );
        var replacement = alertAnalyticsEventInboxService.markProcessing(entry.getId());
        assertThat(replacement.getAttempts()).isEqualTo(original.getAttempts() + 1);
        assertThat(alertAnalyticsEventInboxService.markProcessed(original, null)).isFalse();
        assertThat(alertAnalyticsEventInboxService.markProcessed(replacement, null)).isTrue();
        alertAnalyticsEventInboxService.markFailed(
            original,
            new IllegalStateException("Late old failure")
        );
        var completed = alertAnalyticsEventInboxRepository.findById(entry.getId()).orElseThrow();
        assertThat(completed.getStatus()).isEqualTo(AlertAnalyticsEventInboxStatus.NO_ALERT);
        assertThat(completed.getLastError()).isNull();
        assertThat(alertAnalyticsEventInboxService.markProcessing(entry.getId())).isNull();
    }

    @Test
    void parallelEventsWithOneDeduplicationKeyGiveOneAlert() throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        try {
            for (int iteration = 0; iteration < 5; iteration++) {
                var device = UUID.randomUUID();
                var anomaly = UUID.randomUUID();
                var detectedAt = Instant.now();
                var start = new CountDownLatch(1);
                List<Future<UUID>> attempts = new ArrayList<>();
                for (int attempt = 0; attempt < 2; attempt++) {
                    attempts.add(
                        executor.submit(() -> {
                            start.await();
                            return alertService
                                .handleAnomaly(
                                    new AnomalyDetectedEvent(
                                        UUID.randomUUID(),
                                        device,
                                        anomaly,
                                        "POWER_SPIKE",
                                        "HIGH",
                                        80,
                                        "Parallel deduplication regression",
                                        detectedAt
                                    )
                                )
                                .getId();
                        })
                    );
                }
                start.countDown();
                assertThat(attempts.get(0).get(10, TimeUnit.SECONDS)).isEqualTo(
                    attempts.get(1).get(10, TimeUnit.SECONDS)
                );
                assertThat(
                    jdbc.queryForObject(
                        "select count(*) from alerts where device_id=?",
                        Integer.class,
                        device
                    )
                ).isOne();
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentAcknowledgeAndResolveCannotReopenAnIncidentOrLoseItsHistory() throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        try {
            for (int iteration = 0; iteration < 5; iteration++) {
                var alert = alertService.handleAnomaly(
                    new AnomalyDetectedEvent(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        "POWER_SPIKE",
                        "HIGH",
                        80,
                        "Lifecycle concurrency regression",
                        Instant.now()
                    )
                );
                var start = new CountDownLatch(1);
                var acknowledge = executor.submit(() -> {
                    start.await();
                    return alertService.acknowledge(alert.getId(), null, UserRole.USER, "race-ack");
                });
                var resolve = executor.submit(() -> {
                    start.await();
                    return alertService.resolve(
                        alert.getId(),
                        "Resolved concurrently",
                        null,
                        UserRole.USER,
                        "race-resolve"
                    );
                });
                start.countDown();
                acknowledge.get(15, TimeUnit.SECONDS);
                resolve.get(15, TimeUnit.SECONDS);
                var finalAlert = alertRepository.findById(alert.getId()).orElseThrow();
                assertThat(finalAlert.getStatus()).isEqualTo(AlertStatus.RESOLVED);
                assertThat(finalAlert.getResolvedAt()).isNotNull();
                if (finalAlert.getAcknowledgedAt() != null) {
                    assertThat(finalAlert.getAcknowledgedAt()).isBeforeOrEqualTo(
                        finalAlert.getResolvedAt()
                    );
                }
                assertThat(alertEventRepository.findByAlertIdOrderByCreatedAtDesc(alert.getId()))
                    .filteredOn(event -> event.getEventType() == AlertEventType.RESOLVED)
                    .hasSize(1);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @BeforeEach
    void authenticateApi() {
        restTemplate.getRestTemplate().setInterceptors(
            List.of((request, body, execution) -> {
                request
                    .getHeaders()
                    .setBearerAuth(
                        SignedUserTokens.create(
                            UUID.fromString("11111111-1111-1111-1111-111111111111"),
                            "actor@example.invalid",
                            "USER"
                        )
                    );
                return execution.execute(request, body);
            })
        );
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private AlertService alertService;

    @Autowired
    private AlertEventRepository alertEventRepository;

    @Autowired
    private AlertRepository alertRepository;

    @Autowired
    private AlertSuppressionRepository alertSuppressionRepository;

    @Autowired
    private MaintenanceWindowReadModelRepository maintenanceWindowReadModelRepository;

    @Autowired
    private AlertEscalationService alertEscalationService;

    @Autowired
    private AlertAnalyticsEventInboxService alertAnalyticsEventInboxService;

    @Autowired
    private AlertAnalyticsEventReconciliationService alertAnalyticsEventReconciliationService;

    @Autowired
    private AlertAnalyticsEventInboxRepository alertAnalyticsEventInboxRepository;

    @Autowired
    private MaintenanceWindowProjectionService maintenanceWindowProjectionService;

    @Test
    void staticAlertRoutesAreNotCapturedByAlertIdRoute() {
        ResponseEntity<AlertSummaryResponse> summaryResponse = restTemplate.getForEntity(
            "/alerts/summary",
            AlertSummaryResponse.class
        );

        assertThat(summaryResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(summaryResponse.getBody()).isNotNull();
    }

    @Test
    void everyAlertListReadsItsFiltersFromSeparateParameters() {
        for (String path : List.of("/alerts", "/alerts/summary", "/alerts/page")) {
            assertStatus(path + "?deviceId=&status=&severity=&from=&to=", HttpStatus.OK);
            for (String broken : List.of(
                "deviceId=x",
                "status=WRONG",
                "severity=WRONG",
                "from=yesterday",
                "to=tomorrow"
            )) {
                assertStatus(path + "?" + broken, HttpStatus.BAD_REQUEST);
            }
        }
        assertStatus("/alerts?limit=x", HttpStatus.BAD_REQUEST);
        assertStatus("/alerts/page?limit=x", HttpStatus.OK);
        assertStatus("/alerts/page?page=x", HttpStatus.BAD_REQUEST);
    }

    @Test
    void theContractListsEveryAlertFilterAsAnOptionalQueryParameter() {
        var paths = restTemplate.getForObject("/v3/api-docs", JsonNode.class).path("paths");
        var filters = List.of(
            "deviceId",
            "status",
            "severity",
            "alertType",
            "ruleId",
            "from",
            "to"
        );
        assertFilters(paths, "/alerts", filters, List.of("limit"));
        assertFilters(paths, "/alerts/summary", filters, List.of());
        assertFilters(paths, "/alerts/page", filters, List.of("page", "size"));
        assertFilters(
            paths,
            "/alerts/support/search",
            filters,
            List.of("accountId", "page", "size")
        );
    }

    private void assertStatus(String path, HttpStatus expected) {
        assertThat(restTemplate.getForEntity(path, String.class).getStatusCode())
            .as(path)
            .isEqualTo(expected);
    }

    private static void assertFilters(
        JsonNode paths,
        String path,
        List<String> filters,
        List<String> others
    ) {
        var names = new ArrayList<String>();
        for (var parameter : paths.path(path).path("get").path("parameters")) {
            if (!"query".equals(parameter.path("in").asText())) {
                continue;
            }
            assertThat(parameter.path("required").asBoolean()).isFalse();
            names.add(parameter.path("name").asText());
        }
        assertThat(names)
            .as(path)
            .containsExactlyInAnyOrderElementsOf(
                Stream.concat(filters.stream(), others.stream()).toList()
            );
    }

    @Test
    void anomalyCreatesDeduplicatedAlertAndApiCanAckAndResolve() {
        UUID deviceId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID anomalyId = UUID.randomUUID();
        String ruleId = "power-spike-v2";
        Instant detectedAt = Instant.parse("2026-05-13T12:15:00Z");
        Instant windowStart = Instant.parse("2026-05-13T12:00:00Z");
        Instant windowEnd = Instant.parse("2026-05-13T12:15:00Z");
        AnomalyDetectedEvent event = new AnomalyDetectedEvent(
            eventId,
            deviceId,
            anomalyId,
            ruleId,
            windowStart,
            windowEnd,
            "input-hash-1",
            "POWER_SPIKE",
            "MEDIUM",
            30,
            "A power spike was detected above the normal range.",
            detectedAt
        );

        alertService.handleAnomaly(event);
        alertService.handleAnomaly(event);

        ResponseEntity<List<AlertResponse>> listResponse = restTemplate.exchange(
            "/alerts?deviceId={deviceId}&status=OPEN&severity=WARNING&alertType=POWER_SPIKE&limit=10",
            HttpMethod.GET,
            null,
            new ParameterizedTypeReference<>() {},
            deviceId
        );
        assertThat(listResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listResponse.getBody()).hasSize(1);

        AlertResponse alert = listResponse.getBody().getFirst();
        assertThat(alert.deviceId()).isEqualTo(deviceId);
        assertThat(alert.sourceEventId()).isEqualTo(eventId);
        assertThat(alert.anomalyId()).isEqualTo(anomalyId);
        assertThat(alert.ruleId()).isEqualTo(ruleId);
        assertThat(alert.calculationWindowStart()).isEqualTo(windowStart);
        assertThat(alert.calculationWindowEnd()).isEqualTo(windowEnd);
        assertThat(alert.calculationInputHash()).isEqualTo("input-hash-1");
        assertThat(alert.alertType()).isEqualTo("POWER_SPIKE");
        assertThat(alert.status()).isEqualTo(AlertStatus.OPEN);

        ResponseEntity<AlertActionResponse> ackResponse = restTemplate.postForEntity(
            "/alerts/{id}/ack",
            null,
            AlertActionResponse.class,
            alert.id()
        );
        assertThat(ackResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ackResponse.getBody().status()).isEqualTo(AlertStatus.ACKNOWLEDGED);

        ResponseEntity<AlertActionResponse> resolveResponse = restTemplate.postForEntity(
            "/alerts/{id}/resolve",
            new HttpEntity<>(
                Map.of("reason", "Breaker was inspected and load returned to normal.")
            ),
            AlertActionResponse.class,
            alert.id()
        );
        assertThat(resolveResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resolveResponse.getBody().status()).isEqualTo(AlertStatus.RESOLVED);

        ResponseEntity<AlertResponse> getResponse = restTemplate.getForEntity(
            "/alerts/{id}",
            AlertResponse.class,
            alert.id()
        );
        assertThat(getResponse.getBody().status()).isEqualTo(AlertStatus.RESOLVED);
        assertThat(getResponse.getBody().resolvedAt()).isNotNull();
        assertThat(getResponse.getBody().resolutionReason()).isEqualTo(
            "Breaker was inspected and load returned to normal."
        );
        assertThat(alertEventRepository.findByAlertIdOrderByCreatedAtDesc(alert.id()))
            .hasSize(3)
            .allSatisfy(storedEvent -> {
                assertThat(storedEvent.getPayloadJson()).contains("\"eventId\"");
                assertThat(storedEvent.getPayloadJson()).contains("\"alertId\"");
                assertThat(storedEvent.getPayloadJson()).contains("\"action\"");
                assertThat(storedEvent.getPayloadJson()).contains("\"status\"");
                assertThat(storedEvent.getPayloadJson()).contains("\"context\"");
            });
    }

    @Test
    void sourceEventIdIsIdempotentAcrossEquivalentEvents() {
        UUID deviceId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        AnomalyDetectedEvent event = new AnomalyDetectedEvent(
            eventId,
            deviceId,
            UUID.randomUUID(),
            "POWER_SPIKE",
            "MEDIUM",
            30,
            "A power spike was detected above the normal range.",
            Instant.parse("2026-05-13T12:15:00Z")
        );

        var first = alertService.handleAnomaly(event);
        var second = alertService.handleAnomaly(
            new AnomalyDetectedEvent(
                eventId,
                deviceId,
                UUID.randomUUID(),
                "POWER_SPIKE",
                "MEDIUM",
                30,
                "Duplicate source event.",
                Instant.parse("2026-05-13T12:45:00Z")
            )
        );

        assertThat(second.getId()).isEqualTo(first.getId());
        assertThat(second.getSourceEventId()).isEqualTo(eventId);
    }

    @Test
    void analyticsEventInboxReplaysFailedEventWithoutDuplicateAlert() {
        UUID deviceId = UUID.randomUUID();
        AnomalyDetectedEvent event = new AnomalyDetectedEvent(
            UUID.randomUUID(),
            deviceId,
            UUID.randomUUID(),
            "POWER_SPIKE",
            "MEDIUM",
            30,
            "Replayable power spike.",
            Instant.parse("2026-05-13T12:25:00Z")
        );
        var entry = alertAnalyticsEventInboxService.recordReceived(
            AnalyticsAlertEventHandler.ANOMALY_TOPIC,
            event.eventId(),
            AnalyticsAlertEventHandler.ANOMALY_EVENT_TYPE,
            event
        );
        var claim = alertAnalyticsEventInboxService.markProcessing(entry.getId());
        alertAnalyticsEventInboxService.markFailed(
            claim,
            new IllegalStateException("transient downstream failure")
        );

        alertAnalyticsEventReconciliationService.reconcile(
            alertAnalyticsEventInboxRepository.findById(entry.getId()).orElseThrow()
        );
        alertAnalyticsEventReconciliationService.reconcile(
            alertAnalyticsEventInboxRepository.findById(entry.getId()).orElseThrow()
        );

        var stored = alertAnalyticsEventInboxRepository.findById(entry.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AlertAnalyticsEventInboxStatus.PROCESSED);
        assertThat(stored.getAlertId()).isNotNull();
        assertThat(stored.getAttempts()).isEqualTo(2);
        assertThat(alertRepository.findAll())
            .filteredOn(alert -> event.eventId().equals(alert.getSourceEventId()))
            .hasSize(1);
    }

    @Test
    void maintenanceWindowSuppressesIncomingAnomalyAlertAndAuditsDecision() {
        UUID deviceId = UUID.randomUUID();
        UUID maintenanceWindowId = UUID.randomUUID();
        Instant start = Instant.parse("2026-05-13T20:00:00Z");
        Instant end = Instant.parse("2026-05-13T21:00:00Z");
        maintenanceWindowProjectionService.project(
            maintenanceEvent(
                maintenanceWindowId,
                deviceId,
                start,
                end,
                true,
                1,
                "MAINTENANCE_WINDOW_CREATED"
            )
        );

        UUID eventId = UUID.randomUUID();
        var alert = alertService.handleAnomaly(
            new AnomalyDetectedEvent(
                eventId,
                deviceId,
                UUID.randomUUID(),
                "power-spike-v2",
                start.plusSeconds(600),
                start.plusSeconds(900),
                "input-hash-maintenance",
                "POWER_SPIKE",
                "MEDIUM",
                30,
                "Power spike during planned maintenance.",
                start.plusSeconds(900)
            )
        );

        assertThat(alert).isNull();
        assertThat(alertRepository.findFirstBySourceEventId(eventId)).isEmpty();
        assertThat(alertSuppressionRepository.existsBySourceEventId(eventId)).isTrue();
    }

    @Test
    void maintenanceProjectionIgnoresOlderVersions() {
        UUID deviceId = UUID.randomUUID();
        UUID maintenanceWindowId = UUID.randomUUID();
        Instant start = Instant.parse("2026-05-13T22:00:00Z");
        Instant end = Instant.parse("2026-05-13T23:00:00Z");

        maintenanceWindowProjectionService.project(
            maintenanceEvent(
                maintenanceWindowId,
                deviceId,
                start,
                end,
                true,
                2,
                "MAINTENANCE_WINDOW_UPDATED"
            )
        );
        maintenanceWindowProjectionService.project(
            maintenanceEvent(
                maintenanceWindowId,
                deviceId,
                start,
                end,
                false,
                1,
                "MAINTENANCE_WINDOW_UPDATED"
            )
        );

        assertThat(
            maintenanceWindowReadModelRepository.findById(maintenanceWindowId)
        ).hasValueSatisfying(window -> {
            assertThat(window.getVersion()).isEqualTo(2);
            assertThat(window.isSuppressAlerts()).isTrue();
        });
    }

    @Test
    void maintenanceWindowAutoResolvesExistingOverlappingAlert() {
        UUID deviceId = UUID.randomUUID();
        UUID maintenanceWindowId = UUID.randomUUID();
        Instant start = Instant.parse("2026-05-14T00:00:00Z");
        Instant end = Instant.parse("2026-05-14T01:00:00Z");
        var alert = alertService.handleAnomaly(
            new AnomalyDetectedEvent(
                UUID.randomUUID(),
                deviceId,
                UUID.randomUUID(),
                "power-spike-v2",
                start.plusSeconds(600),
                start.plusSeconds(900),
                "input-hash-before-maintenance",
                "POWER_SPIKE",
                "MEDIUM",
                30,
                "Power spike before maintenance projection arrived.",
                start.plusSeconds(900)
            )
        );

        maintenanceWindowProjectionService.project(
            maintenanceEvent(
                maintenanceWindowId,
                deviceId,
                start,
                end,
                true,
                1,
                "MAINTENANCE_WINDOW_CREATED"
            )
        );

        assertThat(alertRepository.findById(alert.getId())).hasValueSatisfying(stored -> {
            assertThat(stored.getStatus()).isEqualTo(AlertStatus.RESOLVED);
            assertThat(stored.getResolvedAt()).isNotNull();
            assertThat(stored.getResolutionReason()).contains("maintenance window");
        });
        assertThat(
            alertSuppressionRepository.existsByAlertIdAndMaintenanceWindowId(
                alert.getId(),
                maintenanceWindowId
            )
        ).isTrue();
        assertThat(
            alertEventRepository.findByAlertIdOrderByCreatedAtDesc(alert.getId())
        ).anySatisfy(event ->
            assertThat(event.getEventType()).isEqualTo(AlertEventType.AUTO_RESOLVED_BY_MAINTENANCE)
        );
    }

    @Test
    void highAnalyticsSeverityIsPreservedAsHighAlertSeverity() {
        UUID deviceId = UUID.randomUUID();

        var alert = alertService.handleAnomaly(
            new AnomalyDetectedEvent(
                UUID.randomUUID(),
                deviceId,
                UUID.randomUUID(),
                "POWER_SPIKE",
                "HIGH",
                75,
                "A high severity power spike was detected.",
                Instant.parse("2026-05-13T13:15:00Z")
            )
        );

        assertThat(alert.getSeverity().name()).isEqualTo("HIGH");

        ResponseEntity<List<AlertResponse>> listResponse = restTemplate.exchange(
            "/alerts?deviceId={deviceId}&severity=HIGH&alertType=POWER_SPIKE&limit=10",
            HttpMethod.GET,
            null,
            new ParameterizedTypeReference<>() {},
            deviceId
        );
        assertThat(listResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listResponse.getBody()).hasSize(1);
        assertThat(listResponse.getBody().getFirst().severity()).isEqualTo(AlertSeverity.HIGH);
    }

    @Test
    void highMlAnomalyAlertPreservesSourceTraceAndInputHash() {
        UUID deviceId = UUID.randomUUID();
        UUID sourceEventId = UUID.randomUUID();
        UUID anomalyId = UUID.randomUUID();
        Instant detectedAt = Instant.parse("2026-08-19T10:15:00Z");

        var alert = alertService.handleAnomaly(
            new AnomalyDetectedEvent(
                sourceEventId,
                deviceId,
                anomalyId,
                "ml-anomaly-detector-v1",
                detectedAt.minusSeconds(300),
                detectedAt,
                "sha256:ml-anomaly-input",
                "ML_ANOMALY_RISK",
                "HIGH",
                88,
                "Trained anomaly model reported high washer risk.",
                detectedAt
            )
        );

        assertThat(alert).isNotNull();
        assertThat(alert.getStatus()).isEqualTo(AlertStatus.OPEN);
        assertThat(alert.getSeverity().name()).isEqualTo("HIGH");
        assertThat(alert.getSourceEventId()).isEqualTo(sourceEventId);
        assertThat(alert.getAnomalyId()).isEqualTo(anomalyId);
        assertThat(alert.getCalculationInputHash()).isEqualTo("sha256:ml-anomaly-input");
        assertThat(
            alertEventRepository.findByAlertIdOrderByCreatedAtDesc(alert.getId())
        ).anySatisfy(event ->
            assertThat(event.getPayloadJson())
                .contains("\"sourceEventId\":\"" + sourceEventId + "\"")
                .contains("\"calculationInputHash\":\"sha256:ml-anomaly-input\"")
                .contains("Trained anomaly model reported high washer risk.")
        );
    }

    @Test
    void highFailureRiskScoreCreatesOpenIncidentEquivalentAlert() {
        UUID deviceId = UUID.randomUUID();
        UUID sourceEventId = UUID.randomUUID();
        UUID riskScoreId = UUID.randomUUID();
        Instant changedAt = Instant.parse("2026-08-19T11:15:00Z");

        var alert = alertService.handleRiskScoreChanged(
            new RiskScoreChangedEvent(
                sourceEventId,
                deviceId,
                riskScoreId,
                changedAt.minusSeconds(600),
                changedAt,
                "sha256:failure-risk-input",
                0.21,
                0.87,
                "HIGH",
                changedAt
            )
        );

        assertThat(alert).isNotNull();
        assertThat(alert.getStatus()).isEqualTo(AlertStatus.OPEN);
        assertThat(alert.getSeverity().name()).isEqualTo("HIGH");
        assertThat(alert.getAlertType()).isEqualTo("RISK_HIGH");
        assertThat(alert.getRiskScoreId()).isEqualTo(riskScoreId);
        assertThat(alert.getCalculationInputHash()).isEqualTo("sha256:failure-risk-input");
        assertThat(
            alertEventRepository.findByAlertIdOrderByCreatedAtDesc(alert.getId())
        ).anySatisfy(event ->
            assertThat(event.getPayloadJson())
                .contains("\"riskScoreId\":\"" + riskScoreId + "\"")
                .contains("\"calculationInputHash\":\"sha256:failure-risk-input\"")
                .contains("\"currentScore\":0.87")
        );
    }

    @Test
    void lowRiskScoreDoesNotCreateIncidentAlert() {
        UUID deviceId = UUID.randomUUID();
        UUID sourceEventId = UUID.randomUUID();

        var alert = alertService.handleRiskScoreChanged(
            new RiskScoreChangedEvent(
                sourceEventId,
                deviceId,
                UUID.randomUUID(),
                Instant.parse("2026-08-19T12:00:00Z").minusSeconds(600),
                Instant.parse("2026-08-19T12:00:00Z"),
                "sha256:low-risk-input",
                0.18,
                0.22,
                "LOW",
                Instant.parse("2026-08-19T12:00:00Z")
            )
        );

        assertThat(alert).isNull();
        assertThat(alertRepository.findFirstBySourceEventId(sourceEventId)).isEmpty();
    }

    @Test
    void resolvedAlertCreatesNewOpenAlertForRepeatedCondition() {
        UUID deviceId = UUID.randomUUID();
        Instant detectedAt = Instant.parse("2026-05-13T14:15:00Z");

        var first = alertService.handleAnomaly(
            new AnomalyDetectedEvent(
                UUID.randomUUID(),
                deviceId,
                UUID.randomUUID(),
                "POWER_SPIKE",
                "MEDIUM",
                30,
                "Initial power spike.",
                detectedAt
            )
        );
        alertService.resolve(first.getId(), "Investigated.", null, UserRole.ADMIN, "reopen-test");

        var reopened = alertService.handleAnomaly(
            new AnomalyDetectedEvent(
                UUID.randomUUID(),
                deviceId,
                UUID.randomUUID(),
                "POWER_SPIKE",
                "MEDIUM",
                31,
                "Power spike returned after resolution.",
                detectedAt.plusSeconds(600)
            )
        );
        var repeatedWhileOpen = alertService.handleAnomaly(
            new AnomalyDetectedEvent(
                UUID.randomUUID(),
                deviceId,
                UUID.randomUUID(),
                "POWER_SPIKE",
                "MEDIUM",
                32,
                "Same unresolved condition.",
                detectedAt.plusSeconds(900)
            )
        );

        assertThat(reopened.getId()).isNotEqualTo(first.getId());
        assertThat(reopened.getStatus().name()).isEqualTo("OPEN");
        assertThat(repeatedWhileOpen.getId()).isEqualTo(reopened.getId());

        ResponseEntity<List<AlertResponse>> listResponse = restTemplate.exchange(
            "/alerts?deviceId={deviceId}&alertType=POWER_SPIKE&limit=10",
            HttpMethod.GET,
            null,
            new ParameterizedTypeReference<>() {},
            deviceId
        );
        assertThat(listResponse.getBody())
            .filteredOn(alert -> deviceId.equals(alert.deviceId()))
            .extracting(AlertResponse::status)
            .containsExactlyInAnyOrder(AlertStatus.OPEN, AlertStatus.RESOLVED);
    }

    @Test
    void differentHoursAndSeveritiesCreateSeparateAlerts() {
        UUID deviceId = UUID.randomUUID();
        Instant detectedAt = Instant.parse("2026-05-13T16:15:00Z");

        var first = alertService.handleAnomaly(
            new AnomalyDetectedEvent(
                UUID.randomUUID(),
                deviceId,
                UUID.randomUUID(),
                "POWER_SPIKE",
                "MEDIUM",
                30,
                "Initial medium severity alert.",
                detectedAt
            )
        );
        var nextHour = alertService.handleAnomaly(
            new AnomalyDetectedEvent(
                UUID.randomUUID(),
                deviceId,
                UUID.randomUUID(),
                "POWER_SPIKE",
                "MEDIUM",
                31,
                "Same condition in a later hour.",
                detectedAt.plusSeconds(3600)
            )
        );
        var highSeverity = alertService.handleAnomaly(
            new AnomalyDetectedEvent(
                UUID.randomUUID(),
                deviceId,
                UUID.randomUUID(),
                "POWER_SPIKE",
                "HIGH",
                80,
                "Higher severity in the original hour.",
                detectedAt.plusSeconds(300)
            )
        );

        assertThat(nextHour.getId()).isNotEqualTo(first.getId());
        assertThat(highSeverity.getId()).isNotEqualTo(first.getId());
        assertThat(highSeverity.getSeverity().name()).isEqualTo("HIGH");
    }

    @Test
    void concurrentEquivalentEventsCreateOnlyOneAlert() throws Exception {
        UUID deviceId = UUID.randomUUID();
        Instant detectedAt = Instant.parse("2026-05-13T17:15:00Z");
        int workers = 8;
        var executor = Executors.newFixedThreadPool(workers);
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<UUID>> futures = new ArrayList<>();

        try {
            for (int index = 0; index < workers; index++) {
                futures.add(
                    executor.submit(() -> {
                        ready.countDown();
                        start.await();
                        return alertService
                            .handleAnomaly(
                                new AnomalyDetectedEvent(
                                    UUID.randomUUID(),
                                    deviceId,
                                    UUID.randomUUID(),
                                    "CONCURRENT_POWER_SPIKE",
                                    "MEDIUM",
                                    30,
                                    "Concurrent duplicate alert.",
                                    detectedAt
                                )
                            )
                            .getId();
                    })
                );
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<UUID> alertIds = new ArrayList<>();
            for (Future<UUID> future : futures) {
                alertIds.add(future.get(10, TimeUnit.SECONDS));
            }

            assertThat(alertIds).containsOnly(alertIds.getFirst());
            assertThat(alertRepository.findAll())
                .filteredOn(alert -> deviceId.equals(alert.getDeviceId()))
                .filteredOn(alert -> "CONCURRENT_POWER_SPIKE".equals(alert.getAlertType()))
                .hasSize(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void escalationCreatesSingleEventForUnacknowledgedDueAlerts() {
        UUID deviceId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-05-13T18:00:00Z");
        Instant scanTime = createdAt.plusSeconds(31 * 60L);
        var due = alertService.handleAnomaly(
            new AnomalyDetectedEvent(
                UUID.randomUUID(),
                deviceId,
                UUID.randomUUID(),
                "POWER_SPIKE",
                "MEDIUM",
                30,
                "Unacknowledged warning alert.",
                createdAt
            )
        );
        var acknowledged = alertService.handleAnomaly(
            new AnomalyDetectedEvent(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "POWER_SPIKE",
                "CRITICAL",
                95,
                "Acknowledged critical alert.",
                createdAt
            )
        );
        alertService.acknowledge(acknowledged.getId(), null, UserRole.ADMIN, "escalation-test");

        int escalated = alertEscalationService.escalateDueAlerts(scanTime);
        int repeated = alertEscalationService.escalateDueAlerts(scanTime.plusSeconds(60));

        assertThat(escalated).isPositive();
        assertThat(repeated).isZero();
        assertThat(alertEventRepository.findByAlertIdOrderByCreatedAtDesc(due.getId()))
            .filteredOn(event -> event.getEventType() == AlertEventType.ESCALATED)
            .hasSize(1)
            .allSatisfy(event ->
                assertThat(event.getPayloadJson())
                    .contains("\"action\":\"ESCALATED\"")
                    .contains("\"thresholdSeconds\":1800")
            );
        assertThat(alertEventRepository.findByAlertIdOrderByCreatedAtDesc(acknowledged.getId()))
            .filteredOn(event -> event.getEventType() == AlertEventType.ESCALATED)
            .isEmpty();
    }

    @Test
    void alertsPageReturnsFilteredPaginationMetadata() {
        UUID deviceId = UUID.randomUUID();
        for (int index = 0; index < 3; index++) {
            alertService.handleAnomaly(
                new AnomalyDetectedEvent(
                    UUID.randomUUID(),
                    deviceId,
                    UUID.randomUUID(),
                    "PAGE_TEST",
                    "MEDIUM",
                    10 + index,
                    "Page test alert " + index,
                    Instant.parse("2026-05-13T15:15:00Z").plusSeconds(index * 3600L)
                )
            );
        }

        ResponseEntity<AlertPageResponse> firstPage = restTemplate.getForEntity(
            "/alerts/page?deviceId={deviceId}&alertType=PAGE_TEST&page=0&size=2",
            AlertPageResponse.class,
            deviceId
        );
        ResponseEntity<AlertPageResponse> secondPage = restTemplate.getForEntity(
            "/alerts/page?deviceId={deviceId}&alertType=PAGE_TEST&page=1&size=2",
            AlertPageResponse.class,
            deviceId
        );

        assertThat(firstPage.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(firstPage.getBody().content()).hasSize(2);
        assertThat(firstPage.getBody().page()).isZero();
        assertThat(firstPage.getBody().size()).isEqualTo(2);
        assertThat(firstPage.getBody().totalElements()).isEqualTo(3);
        assertThat(firstPage.getBody().totalPages()).isEqualTo(2);
        assertThat(firstPage.getBody().hasNext()).isTrue();
        assertThat(firstPage.getBody().content())
            .extracting(AlertResponse::description)
            .containsExactly("Page test alert 2", "Page test alert 1");

        assertThat(secondPage.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(secondPage.getBody().content()).hasSize(1);
        assertThat(secondPage.getBody().page()).isEqualTo(1);
        assertThat(secondPage.getBody().totalElements()).isEqualTo(3);
        assertThat(secondPage.getBody().totalPages()).isEqualTo(2);
        assertThat(secondPage.getBody().hasNext()).isFalse();
        assertThat(secondPage.getBody().content().getFirst().description()).isEqualTo(
            "Page test alert 0"
        );
    }

    @Autowired
    private DeviceHistoryDeletion deviceHistoryDeletion;

    @Autowired
    private AnalyticsAlertEventHandler analyticsEventHandler;

    @Test
    void purgedInboxCannotBeRecreatedByLateDeliveryOrReconciliation() {
        UUID device = UUID.randomUUID();
        var event = new AnomalyDetectedEvent(
            UUID.randomUUID(),
            device,
            UUID.randomUUID(),
            "DELETE_TEST",
            "MEDIUM",
            10,
            "Synthetic",
            Instant.now()
        );
        var entry = alertAnalyticsEventInboxService.recordReceived(
            AnalyticsAlertEventHandler.ANOMALY_TOPIC,
            event.eventId(),
            AnalyticsAlertEventHandler.ANOMALY_EVENT_TYPE,
            event
        );
        var claim = alertAnalyticsEventInboxService.markProcessing(entry.getId());
        alertAnalyticsEventInboxService.markFailed(
            claim,
            new IllegalStateException("Transient test failure")
        );
        assertThat(
            alertAnalyticsEventInboxRepository.findById(entry.getId()).orElseThrow().getStatus()
        ).isEqualTo(AlertAnalyticsEventInboxStatus.FAILED);
        deviceHistoryDeletion.close(device, true);
        assertThat(analyticsEventHandler.handleAnomaly(event)).isFalse();
        assertThat(analyticsEventHandler.replayAnomaly(entry.getId(), event)).isFalse();
        alertAnalyticsEventInboxService.markFailed(
            claim,
            new IllegalStateException("Late failure")
        );
        assertThat(alertAnalyticsEventInboxRepository.findById(entry.getId())).isEmpty();
    }

    private MaintenanceWindowChangedEvent maintenanceEvent(
        UUID maintenanceWindowId,
        UUID deviceId,
        Instant start,
        Instant end,
        boolean suppressAlerts,
        long version,
        String eventType
    ) {
        return new MaintenanceWindowChangedEvent(
            UUID.randomUUID(),
            MaintenanceWindowEventType.valueOf(eventType),
            maintenanceWindowId,
            UUID.randomUUID(),
            deviceId,
            "Planned maintenance",
            "Maintenance test window",
            start,
            end,
            suppressAlerts,
            true,
            true,
            null,
            null,
            version,
            UUID.randomUUID(),
            Instant.now()
        );
    }
}
