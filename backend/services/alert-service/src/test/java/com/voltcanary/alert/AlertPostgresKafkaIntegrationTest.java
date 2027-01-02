package com.voltcanary.alert;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.alert.access.AlertAccessService;
import com.voltcanary.alert.dto.AlertResponse;
import com.voltcanary.alert.dto.AlertRuleResponse;
import com.voltcanary.alert.repository.DashboardIncidentRepository;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.alert.AlertStatus;
import com.voltcanary.common.events.analytics.AnomalyDetectedEvent;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent.Observation;
import com.voltcanary.common.test.SignedUserTokens;
import com.voltcanary.common.web.DashboardOwnerReadRequest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.redpanda.RedpandaContainer;
import org.testcontainers.utility.DockerImageName;

@Tag("docker")
@Testcontainers
@AutoConfigureTestRestTemplate
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "app.kafka.consume-enabled=true",
        "spring.kafka.consumer.group-id=alert-integration-test",
        "spring.jpa.hibernate.ddl-auto=none",
        "app.alert.authorization.enabled=false",
        "app.alert.notifications.worker-enabled=false",
        "app.alert.reconciliation.enabled=false",
        "app.alert.kafka.retry.max-attempts=2",
        "app.alert.kafka.retry.interval=100ms",
    }
)
@Tag("docker")
class AlertPostgresKafkaIntegrationTest extends SignedUserTest {

    @BeforeEach
    void authenticateUserReads() {
        restTemplate.getRestTemplate().setInterceptors(
            List.of((request, body, execution) -> {
                if (request.getURI().getPath().startsWith("/alert")) {
                    request
                        .getHeaders()
                        .setBearerAuth(
                            SignedUserTokens.create(
                                UUID.fromString("11111111-1111-1111-1111-111111111111"),
                                "actor@example.invalid",
                                "USER"
                            )
                        );
                }
                return execution.execute(request, body);
            })
        );
    }

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    static final RedpandaContainer kafka = new RedpandaContainer(
        DockerImageName.parse("redpandadata/redpanda:v24.2.18")
    );

    @DynamicPropertySource
    static void infrastructureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private AlertAccessService access;

    private static final Duration THRESHOLD_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration OBSERVATION_STEP = Duration.ofSeconds(1);
    private static final long POLL_MILLIS = 100;

    @Test
    void coalescedThresholdWindowReachesTheRuleOwnerOnce() throws Exception {
        UUID account = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        Mockito.doReturn(account).when(access).ownAccount(ArgumentMatchers.anyString());
        Mockito.doReturn(account)
            .when(access)
            .resolveDeviceAccountId(ArgumentMatchers.eq(device), ArgumentMatchers.anyString());
        var saved = restTemplate.postForEntity(
            "/alert-rules",
            Map.of(
                "name",
                "Threshold " + device,
                "metric",
                "temperatureC",
                "ruleType",
                "THRESHOLD",
                "scopeType",
                "DEVICE",
                "scopeId",
                device,
                "severity",
                "WARNING",
                "threshold",
                8,
                "conditionType",
                "ABOVE_THRESHOLD",
                "config",
                Map.of(ThresholdWindowEvent.AUTO_RECOVERY, true)
            ),
            AlertRuleResponse.class
        );
        assertThat(saved.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        var rule = saved.getBody();
        Instant at = rule.updatedAt().truncatedTo(ChronoUnit.MICROS).plus(OBSERVATION_STEP);
        Instant normal = at.plus(OBSERVATION_STEP);
        Instant marker = normal.plus(OBSERVATION_STEP);
        var event = new ThresholdWindowEvent(
            UUID.randomUUID(),
            device,
            rule.id(),
            rule.version(),
            List.of(new Observation(at, true), new Observation(normal, false))
        );
        var next = new ThresholdWindowEvent(
            UUID.randomUUID(),
            device,
            rule.id(),
            rule.version(),
            List.of(new Observation(marker, false))
        );
        Properties properties = new Properties();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        properties.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        properties.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class);
        try (var producer = new KafkaProducer<String, ThresholdWindowEvent>(properties)) {
            for (var payload : List.of(event, event, next)) {
                producer
                    .send(
                        new ProducerRecord<>(ThresholdWindowEvent.TOPIC, device.toString(), payload)
                    )
                    .get(THRESHOLD_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            }
        }
        var deadline = Instant.now().plus(THRESHOLD_TIMEOUT);
        List<Instant> cursors;
        do {
            cursors = jdbc.query(
                "select observed_at from threshold_observations where rule_id=?",
                (row, index) -> row.getTimestamp(1).toInstant(),
                rule.id()
            );
            if (cursors.contains(marker)) {
                break;
            }
            Thread.sleep(POLL_MILLIS);
        } while (Instant.now().isBefore(deadline));
        assertThat(cursors).containsExactly(marker);
        assertThat(
            jdbc.query(
                "select status from alerts where device_id=? and account_id=?",
                (row, index) -> AlertStatus.valueOf(row.getString(1)),
                device,
                account
            )
        ).containsExactly(AlertStatus.RESOLVED);
    }

    @Autowired
    private DashboardIncidentRepository dashboardReads;

    @Test
    void dashboardFullIncidentCountsAreIndependentOfRowsAndNeverDeliverNotifications() {
        UUID user = UUID.randomUUID(),
            account = UUID.randomUUID(),
            device = UUID.randomUUID();
        Instant asOf = Instant.parse("2026-10-08T12:00:00Z");
        ArrayList<Object[]> rows = new ArrayList<>();
        for (int index = 0; index < 250; index++) {
            rows.add(new Object[] {
                UUID.randomUUID(),
                device,
                account,
                "dashboard-" + UUID.randomUUID(),
                "Fixture",
                "Fixture",
                "CRITICAL",
                "OPEN",
                Timestamp.from(asOf.minusSeconds(index + 1)),
            });
        }
        jdbc.batchUpdate(
            "insert into alerts(id,device_id,account_id,deduplication_key,title,description,severity,status,created_at) values(?,?,?,?,?,?,?,?,?)",
            rows
        );
        var frame = new DashboardOwnerReadRequest.TimeFrame(
            asOf.minusSeconds(86400),
            asOf,
            asOf,
            null,
            null
        );
        var request = new DashboardOwnerReadRequest(
            user,
            account,
            List.of(device),
            frame,
            Set.of(),
            List.of(),
            20,
            0,
            "ACTIVE",
            List.of()
        );
        var result = dashboardReads.read(request, List.of(device));
        assertThat(result.path("activeNow").asInt()).isEqualTo(250);
        assertThat(result.path("criticalOpenNow").asInt()).isEqualTo(250);
        assertThat(result.path("createdInInterval").asInt()).isEqualTo(250);
        assertThat(result.path("rows").size()).isEqualTo(20);
        assertThat(result.path("total").asInt()).isEqualTo(250);
        assertThat(result.path("hasNext").asBoolean()).isTrue();
        assertThat(result.path("rows").get(0).path("actions").size()).isZero();
        assertThat(
            restTemplate
                .postForEntity("/internal/dashboard/incidents", request, String.class)
                .getStatusCode()
                .is4xxClientError()
        ).isTrue();
    }

    @Test
    void consumesAnomalyEventAndPersistsAlertInPostgres() throws Exception {
        UUID deviceId = UUID.randomUUID();
        publish(
            new AnomalyDetectedEvent(
                UUID.randomUUID(),
                deviceId,
                UUID.randomUUID(),
                "POWER_SPIKE",
                "MEDIUM",
                30,
                "A power spike was detected.",
                Instant.now()
            )
        );

        assertThat(waitForAlertsContaining(deviceId)).anySatisfy(alert -> {
            assertThat(alert.deviceId()).isEqualTo(deviceId);
            assertThat(alert.alertType()).isEqualTo("POWER_SPIKE");
            assertThat(alert.status()).isEqualTo(AlertStatus.OPEN);
        });
    }

    @Test
    void failedAnomalyEventGoesToDlqAndConsumerContinues() throws Exception {
        publish(
            new AnomalyDetectedEvent(
                UUID.randomUUID(),
                null,
                UUID.randomUUID(),
                "POWER_SPIKE",
                "MEDIUM",
                30,
                "Invalid event without a device id.",
                Instant.now()
            )
        );

        String dlqPayload = waitForDlqPayload("anomaly.detected.dlq.v1");
        assertThat(dlqPayload).contains("Invalid event without a device id.");

        UUID deviceId = UUID.randomUUID();
        publish(
            new AnomalyDetectedEvent(
                UUID.randomUUID(),
                deviceId,
                UUID.randomUUID(),
                "POWER_SPIKE",
                "MEDIUM",
                30,
                "A valid event after a failed one.",
                Instant.now()
            )
        );

        assertThat(waitForAlertsContaining(deviceId)).anySatisfy(alert -> {
            assertThat(alert.deviceId()).isEqualTo(deviceId);
            assertThat(alert.alertType()).isEqualTo("POWER_SPIKE");
            assertThat(alert.status()).isEqualTo(AlertStatus.OPEN);
        });
    }

    private void publish(AnomalyDetectedEvent event) throws Exception {
        Properties properties = new Properties();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        properties.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        properties.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class);
        try (
            KafkaProducer<String, AnomalyDetectedEvent> producer = new KafkaProducer<>(properties)
        ) {
            String key =
                event.deviceId() == null ? event.eventId().toString() : event.deviceId().toString();
            producer.send(new ProducerRecord<>("anomaly.detected.v1", key, event)).get();
        }
    }

    private List<AlertResponse> waitForAlertsContaining(UUID deviceId) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        ResponseEntity<List<AlertResponse>> response = null;
        while (System.nanoTime() < deadline) {
            response = restTemplate.exchange(
                "/alerts",
                HttpMethod.GET,
                null,
                new ParameterizedTypeReference<>() {}
            );
            if (
                response.getStatusCode() == HttpStatus.OK &&
                response.getBody() != null &&
                response
                    .getBody()
                    .stream()
                    .anyMatch(alert -> deviceId.equals(alert.deviceId()))
            ) {
                return response.getBody();
            }
            Thread.sleep(500);
        }
        return response == null || response.getBody() == null ? List.of() : response.getBody();
    }

    private String waitForDlqPayload(String topic) {
        Properties properties = new Properties();
        properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, "alert-dlq-test-" + UUID.randomUUID());
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(properties)) {
            consumer.subscribe(Collections.singletonList(topic));
            long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
            while (System.nanoTime() < deadline) {
                var records = consumer.poll(Duration.ofMillis(500));
                for (var record : records) {
                    if (record.value() != null) {
                        return record.value();
                    }
                }
            }
        }
        return "";
    }
}
