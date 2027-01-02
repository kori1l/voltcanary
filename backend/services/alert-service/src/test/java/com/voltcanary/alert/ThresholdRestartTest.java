package com.voltcanary.alert;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.voltcanary.alert.domain.AlertRule;
import com.voltcanary.alert.domain.AlertRulePolicy;
import com.voltcanary.alert.notification.application.NotificationDeliveryWorker;
import com.voltcanary.alert.notification.domain.NotificationChannel;
import com.voltcanary.alert.notification.provider.WebhookNotificationProviderAdapter;
import com.voltcanary.alert.notification.repository.NotificationAttemptRepository;
import com.voltcanary.alert.notification.repository.NotificationChannelRepository;
import com.voltcanary.alert.repository.AlertRepository;
import com.voltcanary.alert.repository.AlertRuleRepository;
import com.voltcanary.alert.service.AlertLifecycleWrites;
import com.voltcanary.alert.service.ThresholdTransitions;
import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertRuleScopeType;
import com.voltcanary.common.events.alert.AlertRuleType;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.alert.AlertStatus;
import com.voltcanary.common.events.alert.NotificationAttemptStatus;
import com.voltcanary.common.events.alert.NotificationEventType;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent.Observation;
import com.voltcanary.common.test.SignedUserTokens;
import com.voltcanary.common.web.CommercialClient;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.testcontainers.containers.PostgreSQLContainer;

@Tag("docker")
class ThresholdRestartTest {

    enum Phase {
        OPEN,
        RECOVER,
    }

    private static final UUID ACCOUNT = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID DEVICE = UUID.fromString("20000000-0000-4000-8000-000000000002");
    private static final UUID RULE = UUID.fromString("30000000-0000-4000-8000-000000000003");
    private static final Instant START = Instant.parse("2026-12-30T12:00:00Z");
    private static final Duration STEP = Duration.ofMinutes(1);
    private static final Duration PROCESS_TIMEOUT = Duration.ofMinutes(3);
    private static final Duration DELIVERY_TIMEOUT = Duration.ofSeconds(20);
    private static final long POLL_MILLIS = 100;
    private static final int EXPECTED_TRANSITION_RECEIPTS = 4;
    private static final String PRIMARY = "/primary";
    private static final String SECONDARY = "/secondary";
    private static final ObjectMapper JSON = new ObjectMapper();

    @TestConfiguration
    static class LocalBilling {

        @Bean
        @Primary
        CommercialClient localCommercial() {
            return Mockito.mock(CommercialClient.class);
        }
    }

    @Test
    void durableDeliveryAfterJvmRestart() throws Exception {
        var primary = new CopyOnWriteArrayList<NotificationEventType>();
        var secondary = new CopyOnWriteArrayList<NotificationEventType>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                var calls = PRIMARY.equals(exchange.getRequestURI().getPath())
                    ? primary
                    : secondary;
                var message = JSON.readTree(exchange.getRequestBody());
                calls.add(NotificationEventType.parse(message.get("eventType").asText()));
                var response =
                    calls == secondary && calls.size() == 1
                        ? HttpStatus.SERVICE_UNAVAILABLE
                        : HttpStatus.ACCEPTED;
                exchange.sendResponseHeaders(response.value(), -1);
            }
        });
        server.start();
        try (var postgres = new PostgreSQLContainer<>("postgres:16-alpine")) {
            postgres.start();
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            runPhase(postgres, Phase.OPEN, base);
            assertThat(primary).containsExactly(NotificationEventType.ALERT_CREATED);
            assertThat(secondary).containsExactly(NotificationEventType.ALERT_CREATED);
            runPhase(postgres, Phase.RECOVER, base);
            assertThat(primary).containsExactly(
                NotificationEventType.ALERT_CREATED,
                NotificationEventType.ALERT_RECOVERED
            );
            assertThat(secondary).containsExactly(
                NotificationEventType.ALERT_CREATED,
                NotificationEventType.ALERT_CREATED,
                NotificationEventType.ALERT_RECOVERED
            );
        } finally {
            server.stop(0);
        }
    }

    private static void runPhase(
        PostgreSQLContainer<?> postgres,
        Phase phase,
        String base
    ) throws Exception {
        var command = new ProcessBuilder(
            Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-cp",
            System.getProperty("java.class.path"),
            ThresholdRestartTest.class.getName(),
            phase.name(),
            base
        );
        command.environment().put("SPRING_DATASOURCE_URL", postgres.getJdbcUrl());
        command.environment().put("SPRING_DATASOURCE_USERNAME", postgres.getUsername());
        command.environment().put("SPRING_DATASOURCE_PASSWORD", postgres.getPassword());
        var process = command.redirectErrorStream(true).start();
        var logs = Thread.startVirtualThread(() -> {
            try (var reader = process.inputReader()) {
                reader.lines().forEach(System.out::println);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        });
        try {
            assertThat(process.waitFor(PROCESS_TIMEOUT.toSeconds(), TimeUnit.SECONDS)).isTrue();
            logs.join();
            assertThat(process.exitValue()).isZero();
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    public static void main(String[] args) throws Exception {
        var phase = Phase.valueOf(args[0]);
        try (
            var context = new SpringApplicationBuilder(
                AlertServiceApplication.class,
                LocalBilling.class
            ).run(
                "--server.port=0",
                "--server.address=127.0.0.1",
                "--app.kafka.consume-enabled=false",
                "--app.alert.notifications.worker-enabled=false",
                "--app.alert.reconciliation.enabled=false",
                "--app.jwt.key-id=" + SignedUserTokens.KEY_ID,
                "--app.jwt.public-keys=" + SignedUserTokens.PUBLIC_KEYS,
                "--spring.jpa.hibernate.ddl-auto=none",
                "--spring.flyway.enabled=true"
            )
        ) {
            if (phase == Phase.OPEN) {
                seed(context, args[1]);
            }
            var transitions = context.getBean(ThresholdTransitions.class);
            var baseline = new Observation(START, false);
            var spike = new Observation(START.plus(STEP), true);
            var normal = new Observation(spike.at().plus(STEP), false);
            var first = window(baseline, spike);
            transitions.apply(first, UUID.randomUUID());
            var alerts = context.getBean(AlertRepository.class);
            if (phase == Phase.OPEN) {
                assertThat(alerts.count()).isZero();
            }
            transitions.apply(first, ACCOUNT);
            var alert = alerts.findAll().getFirst();
            if (phase == Phase.OPEN) {
                context
                    .getBean(AlertLifecycleWrites.class)
                    .acknowledge(alert.getId(), ACCOUNT, null);
            } else {
                assertThat(alert.getStatus()).isEqualTo(AlertStatus.ACKNOWLEDGED);
                transitions.apply(window(baseline), ACCOUNT);
                assertThat(alerts.findAll().getFirst().getStatus()).isEqualTo(
                    AlertStatus.ACKNOWLEDGED
                );
                var recovery = window(baseline, spike, normal);
                transitions.apply(recovery, ACCOUNT);
                transitions.apply(recovery, ACCOUNT);
                transitions.apply(first, ACCOUNT);
                var resolved = alerts.findAll().getFirst();
                assertThat(resolved.getStatus()).isEqualTo(AlertStatus.RESOLVED);
                assertThat(resolved.getResolvedAt()).isEqualTo(normal.at());
            }
            assertThat(alerts.count()).isOne();
            var attempts = context.getBean(NotificationAttemptRepository.class);
            var deadline = Instant.now().plus(DELIVERY_TIMEOUT);
            do {
                if (phase == Phase.RECOVER) {
                    context.getBean(NotificationDeliveryWorker.class).processAvailable();
                }
                var statuses = attempts
                    .findAll()
                    .stream()
                    .map(row -> row.getStatus())
                    .toList();
                if (
                    phase == Phase.OPEN &&
                    statuses.contains(NotificationAttemptStatus.RETRYING) &&
                    statuses.contains(NotificationAttemptStatus.SENT)
                ) {
                    return;
                }
                if (
                    phase == Phase.RECOVER &&
                    statuses.size() == EXPECTED_TRANSITION_RECEIPTS &&
                    statuses.stream().allMatch(status -> status == NotificationAttemptStatus.SENT)
                ) {
                    return;
                }
                Thread.sleep(POLL_MILLIS);
            } while (Instant.now().isBefore(deadline));
            throw new AssertionError(
                attempts
                    .findAll()
                    .stream()
                    .map(row -> row.getStatus())
                    .toList()
            );
        }
    }

    private static ThresholdWindowEvent window(Observation... points) {
        return new ThresholdWindowEvent(
            UUID.randomUUID(),
            DEVICE,
            RULE,
            AlertRulePolicy.INITIAL_VERSION,
            List.of(points)
        );
    }

    private static void seed(ConfigurableApplicationContext context, String base) throws Exception {
        var channels = context.getBean(NotificationChannelRepository.class);
        for (var path : List.of(PRIMARY, SECONDARY)) {
            var channel = new NotificationChannel();
            channel.setId(UUID.randomUUID());
            channel.setAccountId(ACCOUNT);
            channel.setName(path);
            channel.setEnabled(true);
            channel.setChannelType(
                context.getBean(WebhookNotificationProviderAdapter.class).channelType()
            );
            channel.setConfigJson(JSON.writeValueAsString(Map.of("url", base + path)));
            channel.setCreatedAt(Instant.now());
            channel.setUpdatedAt(channel.getCreatedAt());
            channels.saveAndFlush(channel);
        }
        var rule = new AlertRule();
        rule.setId(RULE);
        rule.setAccountId(ACCOUNT);
        rule.setRuleType(AlertRuleType.THRESHOLD);
        rule.setName("Temperature");
        rule.setMetric("temperatureC");
        rule.setSeverity(AlertSeverity.WARNING);
        rule.setScopeType(AlertRuleScopeType.DEVICE);
        rule.setScopeId(DEVICE);
        rule.setConditionType(AlertRuleConditionType.ABOVE_THRESHOLD);
        rule.setThreshold(BigDecimal.valueOf(8));
        rule.setEnabled(true);
        rule.setCooldownSeconds(AlertRulePolicy.DEFAULT_COOLDOWN_SECONDS);
        rule.setDeduplicationWindowSeconds(AlertRulePolicy.DEFAULT_DEDUPLICATION_WINDOW_SECONDS);
        rule.setNotificationChannelIdsJson(
            JSON.writeValueAsString(
                channels.findAll().stream().map(NotificationChannel::getId).toList()
            )
        );
        rule.setConfigJson("{\"autoRecovery\":true}");
        rule.setVersion(AlertRulePolicy.INITIAL_VERSION);
        rule.setCreatedAt(START.minus(STEP));
        rule.setUpdatedAt(START.minus(STEP));
        context.getBean(AlertRuleRepository.class).saveAndFlush(rule);
    }
}
