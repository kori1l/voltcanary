package com.voltcanary.alert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import com.sun.net.httpserver.HttpServer;
import com.voltcanary.alert.access.AlertAccessService;
import com.voltcanary.alert.domain.Alert;
import com.voltcanary.alert.domain.AlertStatus;
import com.voltcanary.alert.dto.AlertRuleResponse;
import com.voltcanary.alert.notification.application.NotificationAttemptLeases;
import com.voltcanary.alert.notification.application.NotificationAttemptService;
import com.voltcanary.alert.notification.application.NotificationDeliveryWorker;
import com.voltcanary.alert.notification.domain.NotificationAttempt;
import com.voltcanary.alert.notification.domain.NotificationAttemptStatus;
import com.voltcanary.alert.notification.domain.NotificationChannelType;
import com.voltcanary.alert.notification.domain.NotificationEventType;
import com.voltcanary.alert.notification.dto.NotificationAttemptResponse;
import com.voltcanary.alert.notification.dto.NotificationChannelDiagnosticsResponse;
import com.voltcanary.alert.notification.dto.NotificationChannelResponse;
import com.voltcanary.alert.notification.port.AlertNotificationPort;
import com.voltcanary.alert.notification.port.AlertNotificationRequest;
import com.voltcanary.alert.notification.repository.NotificationAttemptRepository;
import com.voltcanary.alert.notification.repository.NotificationChannelRepository;
import com.voltcanary.alert.repository.AlertEventRepository;
import com.voltcanary.alert.repository.AlertRepository;
import com.voltcanary.alert.service.AlertCreationWrites;
import com.voltcanary.alert.service.AlertLifecycleWrites;
import com.voltcanary.alert.service.AlertService;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.analytics.AnomalyDetectedEvent;
import com.voltcanary.common.test.SignedUserTokens;
import com.voltcanary.common.web.Commercial;
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.common.web.UsageDenied;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@AutoConfigureTestRestTemplate
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "app.kafka.consume-enabled=false",
        "spring.datasource.url=jdbc:h2:mem:notification-channel-api;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=false",
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=true",
        "app.alert.notifications.worker-enabled=false",
        "app.alert.reconciliation.enabled=false",
        "app.alert.authorization.enabled=false",
    }
)
class NotificationChannelApiTest extends SignedUserTest {

    @MockitoBean
    private CommercialClient commercial;

    @MockitoSpyBean
    private AlertAccessService accountAccess;

    @Autowired
    private MeterRegistry meters;

    @BeforeEach
    void accountOwnership() {
        Mockito.doReturn(ACCOUNT_ID).when(accountAccess).ownAccount(USER_ID.toString());
        Mockito.doReturn(OTHER_ACCOUNT_ID)
            .when(accountAccess)
            .ownAccount(OTHER_ACCOUNT_ID.toString());
    }

    private static final UUID USER_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private final UUID ACCOUNT_ID = UUID.randomUUID();
    private final UUID OTHER_ACCOUNT_ID = UUID.randomUUID();

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private AlertService alertService;

    @Autowired
    private AlertRepository alertRepository;

    @Autowired
    private AlertEventRepository alertEventRepository;

    @Autowired
    private NotificationAttemptService notificationAttemptService;

    @Autowired
    private NotificationAttemptLeases notificationAttemptLeases;

    @Autowired
    private AlertNotificationPort alertNotificationPort;

    @Autowired
    private NotificationChannelRepository notificationChannelRepository;

    @Autowired
    private NotificationAttemptRepository notificationAttemptRepository;

    private HttpServer webhookServer;

    @Autowired
    private NotificationDeliveryWorker deliveryWorker;

    @Autowired
    private AlertCreationWrites creation;

    @Autowired
    private AlertLifecycleWrites lifecycle;

    private AnomalyDetectedEvent deviation(UUID device, UUID rule, Instant at) {
        return new AnomalyDetectedEvent(
            UUID.randomUUID(),
            device,
            UUID.randomUUID(),
            rule.toString(),
            at,
            at,
            null,
            "THRESHOLD",
            "MEDIUM",
            30,
            "Temperature exceeded",
            at
        );
    }

    @Test
    void theHttpClientNeverLogsRequestLinesWithProviderSecrets() {
        var root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        Level level = root.getLevel();
        root.setLevel(Level.DEBUG);
        try {
            assertThat(
                LoggerFactory.getLogger(
                    "sun.net.www.protocol.http.HttpURLConnection"
                ).isDebugEnabled()
            ).isFalse();
        } finally {
            root.setLevel(level);
        }
    }

    @Test
    void sameDeviceAndSeverityDoNotMergeDistinctRulesOrReplayTheSameRule() {
        UUID device = UUID.randomUUID();
        var primary = createRule(List.of());
        assertThat(primary.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(createRule(List.of()).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        var secondary = createRule("Backup temperature", List.of());
        assertThat(secondary.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        UUID first = primary.getBody().id();
        UUID second = secondary.getBody().id();
        Instant at = Instant.now();
        var event = deviation(device, first, at);
        var opened = creation.handleAnomaly(event, ACCOUNT_ID);
        var other = creation.handleAnomaly(deviation(device, second, at), ACCOUNT_ID);
        assertThat(other.getId()).isNotEqualTo(opened.getId());
        lifecycle.acknowledge(opened.getId(), USER_ID, null);
        assertThat(creation.handleAnomaly(event, ACCOUNT_ID).getId()).isEqualTo(opened.getId());
        assertThat(
            creation.handleAnomaly(deviation(device, first, at), ACCOUNT_ID).getId()
        ).isEqualTo(opened.getId());
        lifecycle.resolve(opened.getId(), null, USER_ID, null);
        var reopened = creation.handleAnomaly(deviation(device, first, at), ACCOUNT_ID);
        assertThat(reopened.getId()).isNotIn(opened.getId(), other.getId());
        assertThat(
            creation.handleAnomaly(deviation(device, first, at), ACCOUNT_ID).getId()
        ).isEqualTo(reopened.getId());
        assertThat(
            creation.handleAnomaly(deviation(device, second, at), ACCOUNT_ID).getId()
        ).isEqualTo(other.getId());
    }

    private static final String RULES = "/alert-rules";
    private static final String CHANNEL_IDS = "notificationChannelIds";
    private static final Duration DELIVERY_TIMEOUT = Duration.ofSeconds(10);
    private static final long POLL_MILLIS = 50;

    @Test
    void emptySelectionUsesAccountChannelsAndRespectsDisabledPreferences() throws Exception {
        webhookServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        webhookServer.start();
        UUID channel = destination(ACCOUNT_ID, "/paused");
        var preference = restTemplate.exchange(
            "/alerts/notification-preferences",
            HttpMethod.PUT,
            entity(ACCOUNT_ID, Map.of("enabled", false)),
            String.class
        );
        assertThat(preference.getStatusCode().is2xxSuccessful()).isTrue();
        var alert = saveAlertWithAccount();
        alert.setRuleId(createRule(List.of()).getBody().id().toString());
        alertRepository.saveAndFlush(alert);
        alertNotificationPort.alertCreated(
            AlertNotificationRequest.fromAlert(
                alert,
                UUID.randomUUID(),
                NotificationEventType.ALERT_CREATED,
                Instant.now()
            )
        );
        assertThat(waitForAttempts(alert.getId(), NotificationAttemptStatus.DISABLED))
            .extracting(NotificationAttemptResponse::channelId)
            .containsExactly(channel);
    }

    @Test
    void demonstrationAlertStaysInTheProductAndUnknownOriginIsRetried() throws Exception {
        var calls = new AtomicInteger();
        webhookServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        webhookServer.createContext("/demo", exchange -> {
            try (exchange) {
                calls.incrementAndGet();
                exchange.sendResponseHeaders(HttpStatus.ACCEPTED.value(), -1);
            }
        });
        webhookServer.start();
        destination(ACCOUNT_ID, "/demo");
        var alert = saveAlertWithAccount();
        Mockito.when(commercial.demonstration(ACCOUNT_ID, alert.getDeviceId()))
            .thenThrow(CommercialClient.conflict(null))
            .thenReturn(true);
        alertNotificationPort.alertCreated(
            AlertNotificationRequest.fromAlert(
                alert,
                UUID.randomUUID(),
                NotificationEventType.ALERT_CREATED,
                Instant.now()
            )
        );
        var retry = waitForAttempts(alert.getId(), NotificationAttemptStatus.RETRYING);
        assertThat(calls.get()).isZero();
        assertThat(deliveryWorker.processAttemptNow(retry.getFirst().id()).getStatus()).isIn(
            NotificationAttemptStatus.RETRYING,
            NotificationAttemptStatus.DISABLED
        );
        waitForAttempts(alert.getId(), NotificationAttemptStatus.DISABLED);
        assertThat(alertRepository.findById(alert.getId())).isPresent();
        assertThat(calls.get()).isZero();
    }

    @Test
    void refusedAndExhaustedDeliveriesFailWithTheirReason() throws Exception {
        webhookServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        answer("/refused", HttpStatus.BAD_REQUEST);
        answer("/broken", HttpStatus.SERVICE_UNAVAILABLE);
        webhookServer.start();
        UUID refused = destination(ACCOUNT_ID, "/refused");
        UUID broken = destination(ACCOUNT_ID, "/broken");
        double failed = failedDeliveries();

        var permanent = deliveryWorker.processAttemptNow(
            pending(saveAlertWithAccount(), refused).getId()
        );
        assertThat(permanent.getStatus()).isEqualTo(NotificationAttemptStatus.FAILED);
        assertThat(permanent.isRetryExhausted()).isFalse();

        var last = pending(saveAlertWithAccount(), broken);
        last.setMaxAttempts(2);
        last.setRetryCount(1);
        notificationAttemptRepository.saveAndFlush(last);
        var exhausted = deliveryWorker.processAttemptNow(last.getId());
        assertThat(exhausted.getStatus()).isEqualTo(NotificationAttemptStatus.FAILED);
        assertThat(exhausted.isRetryExhausted()).isTrue();
        assertThat(failedDeliveries()).isEqualTo(failed + 2);
    }

    @Test
    void anAlertThatLeftTheAccountIsNeverDelivered() throws Exception {
        webhookServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        webhookServer.start();
        UUID channel = destination(ACCOUNT_ID, "/unused");
        Alert moved = saveAlertWithAccount();
        var movedAttempt = pending(moved, channel);
        moved.setAccountId(OTHER_ACCOUNT_ID);
        alertRepository.saveAndFlush(moved);
        Alert ownerless = saveAlertWithAccount();
        var ownerlessAttempt = pending(ownerless, channel);
        ownerless.setAccountId(null);
        alertRepository.saveAndFlush(ownerless);

        var changed = deliveryWorker.processAttemptNow(movedAttempt.getId());
        assertThat(changed.getStatus()).isEqualTo(NotificationAttemptStatus.FAILED);
        assertThat(changed.getLastErrorCode()).isEqualTo("ALERT_ACCOUNT_CHANGED");
        assertThat(
            deliveryWorker.processAttemptNow(ownerlessAttempt.getId()).getLastErrorCode()
        ).isEqualTo("ALERT_NOT_FOUND");
    }

    private void answer(String path, HttpStatus status) {
        webhookServer.createContext(path, exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                exchange.sendResponseHeaders(status.value(), -1);
            }
        });
    }

    private NotificationAttempt pending(Alert alert, UUID channel) {
        return notificationAttemptService.createPendingAttempt(
            AlertNotificationRequest.fromAlert(
                alert,
                UUID.randomUUID(),
                NotificationEventType.ALERT_CREATED,
                Instant.now()
            ),
            notificationChannelRepository.findById(channel).orElseThrow()
        );
    }

    private double failedDeliveries() {
        var counter = meters
            .find("alert.notifications.deliveries")
            .tags("channelType", "WEBHOOK", "status", "failed")
            .counter();
        return counter == null ? 0 : counter.count();
    }

    private UUID destination(UUID account, String path) {
        String url = "http://localhost:" + webhookServer.getAddress().getPort() + path;
        var created = restTemplate.exchange(
            "/alerts/notification-channels",
            HttpMethod.POST,
            entity(
                account,
                Map.of(
                    "name",
                    path,
                    "channelType",
                    "WEBHOOK",
                    "config",
                    Map.of("url", url),
                    "enabled",
                    true
                )
            ),
            NotificationChannelResponse.class
        );
        assertThat(created.getStatusCode().is2xxSuccessful()).isTrue();
        return created.getBody().id();
    }

    private ResponseEntity<AlertRuleResponse> createRule(List<UUID> ids) {
        return createRule("Temperature", ids);
    }

    private ResponseEntity<AlertRuleResponse> createRule(String name, List<UUID> ids) {
        return restTemplate.exchange(
            RULES,
            HttpMethod.POST,
            entity(
                ACCOUNT_ID,
                Map.of(
                    "name",
                    name,
                    "ruleType",
                    "THRESHOLD",
                    "metric",
                    "temperature",
                    "conditionType",
                    "ABOVE_THRESHOLD",
                    "threshold",
                    8,
                    "severity",
                    "WARNING",
                    CHANNEL_IDS,
                    ids
                )
            ),
            AlertRuleResponse.class
        );
    }

    @Test
    void ruleRejectsPartialSelectionAndRetriesOnlyFailedRecipient() throws Exception {
        var primary = new AtomicInteger();
        var secondary = new AtomicInteger();
        var unrelated = new AtomicInteger();
        webhookServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var sinks = Map.of("/first", primary, "/second", secondary, "/other", unrelated);
        sinks.forEach((path, counter) ->
            webhookServer.createContext(path, exchange -> {
                try (exchange) {
                    exchange.getRequestBody().readAllBytes();
                    int calls = counter.incrementAndGet();
                    var status =
                        counter == secondary && calls == 1
                            ? HttpStatus.SERVICE_UNAVAILABLE
                            : HttpStatus.ACCEPTED;
                    exchange.sendResponseHeaders(status.value(), -1);
                }
            })
        );
        webhookServer.start();
        UUID first = destination(ACCOUNT_ID, "/first");
        UUID second = destination(ACCOUNT_ID, "/second");
        UUID third = destination(ACCOUNT_ID, "/other");
        UUID foreign = destination(OTHER_ACCOUNT_ID, "/other");
        assertThat(createRule(List.of(first, foreign)).getStatusCode()).isEqualTo(
            HttpStatus.FORBIDDEN
        );
        assertThat(createRule(List.of(first, first)).getStatusCode()).isEqualTo(
            HttpStatus.BAD_REQUEST
        );
        var rule = createRule(List.of(first, second));
        assertThat(rule.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(rule.getBody().notificationChannelIds()).containsExactly(first, second);
        Alert alert = saveAlertWithAccount();
        alert.setRuleId(rule.getBody().id().toString());
        alertRepository.saveAndFlush(alert);
        var request = AlertNotificationRequest.fromAlert(
            alert,
            UUID.randomUUID(),
            NotificationEventType.ALERT_CREATED,
            Instant.now()
        );
        alertNotificationPort.alertCreated(request);
        var retry = waitForAttempts(alert.getId(), NotificationAttemptStatus.RETRYING);
        assertThat(retry)
            .extracting(NotificationAttemptResponse::channelId)
            .containsExactlyInAnyOrder(first, second);
        assertThat(retry).anyMatch(
            attempt ->
                second.equals(attempt.channelId()) &&
                attempt.status() == NotificationAttemptStatus.RETRYING
        );
        alertNotificationPort.alertCreated(request);
        Instant deadline = Instant.now().plus(DELIVERY_TIMEOUT);
        while (Instant.now().isBefore(deadline)) {
            deliveryWorker.processAvailable();
            var rows = notificationAttemptRepository.findByAlertIdOrderByCreatedAtDesc(
                alert.getId()
            );
            if (rows.stream().allMatch(row -> row.getStatus() == NotificationAttemptStatus.SENT)) {
                break;
            }
            Thread.sleep(POLL_MILLIS);
        }
        var sent = notificationAttemptRepository.findByAlertIdOrderByCreatedAtDesc(alert.getId());
        assertThat(sent)
            .hasSize(2)
            .allMatch(row -> row.getStatus() == NotificationAttemptStatus.SENT);
        var stale = notificationAttemptService.createPendingAttempt(
            request,
            notificationChannelRepository.findById(third).orElseThrow()
        );
        assertThat(deliveryWorker.processAttemptNow(stale.getId()).getStatus()).isEqualTo(
            NotificationAttemptStatus.DISABLED
        );
        var changed = notificationChannelRepository.findById(first).orElseThrow();
        changed.setConfigJson(
            notificationChannelRepository.findById(third).orElseThrow().getConfigJson()
        );
        changed.setUpdatedAt(Instant.now());
        notificationChannelRepository.saveAndFlush(changed);
        alert.setStatus(AlertStatus.RESOLVED);
        alert.setResolvedAt(Instant.now());
        alertRepository.saveAndFlush(alert);
        var recovery = notificationAttemptService.createPendingAttempt(
            AlertNotificationRequest.fromAlert(
                alert,
                UUID.randomUUID(),
                NotificationEventType.ALERT_RECOVERED,
                alert.getResolvedAt()
            ),
            changed
        );
        assertThat(deliveryWorker.processAttemptNow(recovery.getId()).getStatus()).isEqualTo(
            NotificationAttemptStatus.DISABLED
        );
        assertThat(primary.get()).isOne();
        assertThat(secondary.get()).isEqualTo(2);
        assertThat(unrelated.get()).isZero();
    }

    @AfterEach
    void tearDown() {
        if (webhookServer != null) {
            webhookServer.stop(0);
        }
    }

    @Test
    void channelCrudIsScopedByAccountAndUsesCredentialsRef() {
        ResponseEntity<List<NotificationChannelResponse>> initialListResponse =
            restTemplate.exchange(
                "/alerts/notification-channels",
                HttpMethod.GET,
                entity(ACCOUNT_ID, null),
                new ParameterizedTypeReference<>() {}
            );
        assertThat(initialListResponse.getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<NotificationChannelResponse> createResponse = restTemplate.exchange(
            "/alerts/notification-channels",
            HttpMethod.POST,
            entity(
                ACCOUNT_ID,
                Map.of(
                    "name",
                    "Ops webhook",
                    "channelType",
                    "webhook",
                    "config",
                    Map.of(
                        "url",
                        "http://127.0.0.1:19999/ops-primary-webhook",
                        "headers",
                        Map.of("X-Team", "ops")
                    ),
                    "credentialsRef",
                    "vault://alerts/webhooks/ops",
                    "enabled",
                    true
                )
            ),
            NotificationChannelResponse.class
        );

        assertThat(createResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        NotificationChannelResponse created = createResponse.getBody();
        assertThat(created.accountId()).isEqualTo(ACCOUNT_ID);
        assertThat(created.channelType()).isEqualTo(NotificationChannelType.WEBHOOK);
        assertThat(created.credentialsRef()).isEqualTo("vault://alerts/webhooks/ops");
        assertThat(created.config()).containsEntry(
            "url",
            "http://127.0.0.1:19999/ops-primary-webhook"
        );
        assertThat(created.enabled()).isTrue();

        ResponseEntity<List<NotificationChannelResponse>> listResponse = restTemplate.exchange(
            "/alerts/notification-channels",
            HttpMethod.GET,
            entity(ACCOUNT_ID, null),
            new ParameterizedTypeReference<>() {}
        );
        ResponseEntity<List<NotificationChannelResponse>> otherAccountListResponse =
            restTemplate.exchange(
                "/alerts/notification-channels",
                HttpMethod.GET,
                entity(OTHER_ACCOUNT_ID, null),
                new ParameterizedTypeReference<>() {}
            );

        assertThat(listResponse.getBody())
            .extracting(NotificationChannelResponse::id)
            .contains(created.id());
        assertThat(otherAccountListResponse.getBody()).isEmpty();

        ResponseEntity<NotificationChannelResponse> disableResponse = restTemplate.exchange(
            "/alerts/notification-channels/{id}/disable",
            HttpMethod.POST,
            entity(ACCOUNT_ID, null),
            NotificationChannelResponse.class,
            created.id()
        );
        assertThat(disableResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(disableResponse.getBody().enabled()).isFalse();

        ResponseEntity<NotificationChannelResponse> updateResponse = restTemplate.exchange(
            "/alerts/notification-channels/{id}",
            HttpMethod.PUT,
            entity(
                ACCOUNT_ID,
                Map.of(
                    "name",
                    "Ops webhook updated",
                    "config",
                    Map.of("url", "http://127.0.0.1:19999/ops-secondary-webhook")
                )
            ),
            NotificationChannelResponse.class,
            created.id()
        );
        assertThat(updateResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(updateResponse.getBody().name()).isEqualTo("Ops webhook updated");
        assertThat(updateResponse.getBody().config()).containsEntry(
            "url",
            "http://127.0.0.1:19999/ops-secondary-webhook"
        );

        ResponseEntity<Void> deleteResponse = restTemplate.exchange(
            "/alerts/notification-channels/{id}",
            HttpMethod.DELETE,
            entity(ACCOUNT_ID, null),
            Void.class,
            created.id()
        );
        assertThat(deleteResponse.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    }

    @Test
    void configRejectsInlineSecrets() {
        ResponseEntity<String> response = restTemplate.exchange(
            "/alerts/notification-channels",
            HttpMethod.POST,
            entity(
                ACCOUNT_ID,
                Map.of(
                    "name",
                    "Unsafe webhook",
                    "channelType",
                    "WEBHOOK",
                    "config",
                    Map.of("headers", Map.of("AuthorizationToken", "secret-value"))
                )
            ),
            String.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void testDeliveryCreatesAttemptWithoutAlertLifecycleRows(boolean exhausted) throws Exception {
        if (exhausted) {
            var denied = new Commercial.Decision(
                Commercial.Reason.EXHAUSTED,
                Commercial.Recovery.WAIT_OR_UPGRADE,
                Commercial.Meter.NOTIFICATION,
                0,
                null
            );
            Mockito.doThrow(new UsageDenied(denied))
                .when(commercial)
                .require(ArgumentMatchers.any());
        }
        UUID accountId = UUID.randomUUID();
        AtomicInteger requests = new AtomicInteger();
        AtomicReference<String> requestBody = new AtomicReference<>("");
        webhookServer = HttpServer.create(new InetSocketAddress(0), 0);
        webhookServer.createContext("/test", exchange -> {
            requests.incrementAndGet();
            requestBody.set(
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)
            );
            byte[] response = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(202, response.length);
            try (OutputStream body = exchange.getResponseBody()) {
                body.write(response);
            }
        });
        webhookServer.start();
        String webhookUrl = "http://localhost:" + webhookServer.getAddress().getPort() + "/test";
        long alertCountBefore = alertRepository.count();
        long alertEventCountBefore = alertEventRepository.count();
        ResponseEntity<NotificationChannelResponse> createChannelResponse = restTemplate.exchange(
            "/alerts/notification-channels",
            HttpMethod.POST,
            entity(
                accountId,
                Map.of(
                    "name",
                    "Test webhook",
                    "channelType",
                    "WEBHOOK",
                    "config",
                    Map.of("url", webhookUrl),
                    "enabled",
                    true
                )
            ),
            NotificationChannelResponse.class
        );

        ResponseEntity<NotificationAttemptResponse> response = restTemplate.exchange(
            "/alerts/notification-channels/{id}/test",
            HttpMethod.POST,
            entity(
                accountId,
                Map.of(
                    "sample",
                    Map.of(
                        "title",
                        "Ops delivery test",
                        "severity",
                        "INFO",
                        "alertType",
                        "NOTIFICATION_TEST"
                    )
                )
            ),
            NotificationAttemptResponse.class,
            createChannelResponse.getBody().id()
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().alertId()).isNull();
        assertThat(response.getBody().deliveryEventType()).isEqualTo(
            NotificationEventType.NOTIFICATION_TEST
        );
        if (exhausted) {
            assertThat(response.getBody().status()).isEqualTo(NotificationAttemptStatus.DISABLED);
            assertThat(requests.get()).isZero();
            assertThat(alertRepository.count()).isEqualTo(alertCountBefore);
            assertThat(alertEventRepository.count()).isEqualTo(alertEventCountBefore);
            return;
        }
        assertThat(response.getBody().status()).isEqualTo(NotificationAttemptStatus.SENT);
        assertThat(response.getBody().maxAttempts()).isEqualTo(3);
        assertThat(response.getBody().retryExhausted()).isFalse();
        assertThat(requests.get()).isEqualTo(1);
        assertThat(requestBody.get()).contains("\"eventType\":\"NOTIFICATION_TEST\"");
        assertThat(requestBody.get()).contains("Ops delivery test");
        assertThat(alertRepository.count()).isEqualTo(alertCountBefore);
        assertThat(alertEventRepository.count()).isEqualTo(alertEventCountBefore);
    }

    @Test
    void testDeliveryRejectsSecretLikePayloadKeysWithoutPersistingAttempt() {
        UUID accountId = UUID.randomUUID();
        ResponseEntity<NotificationChannelResponse> createChannelResponse = restTemplate.exchange(
            "/alerts/notification-channels",
            HttpMethod.POST,
            entity(
                accountId,
                Map.of(
                    "name",
                    "Unsafe test webhook",
                    "channelType",
                    "WEBHOOK",
                    "config",
                    Map.of("url", "http://127.0.0.1:19999/safe-webhook"),
                    "enabled",
                    true
                )
            ),
            NotificationChannelResponse.class
        );
        long attemptsBefore = notificationAttemptRepository.count();

        ResponseEntity<String> response = restTemplate.exchange(
            "/alerts/notification-channels/{id}/test",
            HttpMethod.POST,
            entity(accountId, Map.of("sample", Map.of("botToken", "secret-value"))),
            String.class,
            createChannelResponse.getBody().id()
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(notificationAttemptRepository.count()).isEqualTo(attemptsBefore);
    }

    @Test
    void diagnosticsAreScopedAndRedactProviderSummaries() {
        UUID accountId = UUID.randomUUID();
        ResponseEntity<NotificationChannelResponse> createChannelResponse = restTemplate.exchange(
            "/alerts/notification-channels",
            HttpMethod.POST,
            entity(
                accountId,
                Map.of(
                    "name",
                    "Slack placeholder",
                    "channelType",
                    "SLACK",
                    "config",
                    Map.of("routingKey", "ops"),
                    "enabled",
                    true
                )
            ),
            NotificationChannelResponse.class
        );
        var channel = notificationChannelRepository
            .findById(createChannelResponse.getBody().id())
            .orElseThrow();
        var attempt = notificationAttemptService.createTestAttempt(channel, Map.of());
        notificationAttemptLeases.markFailed(
            notificationAttemptLeases
                .claimAttempt(attempt.getId(), "test", Duration.ofMinutes(1))
                .orElseThrow(),
            "HTTP_401",
            "provider rejected token=super-secret-value",
            true
        );

        ResponseEntity<NotificationChannelDiagnosticsResponse> response = restTemplate.exchange(
            "/alerts/notification-channels/{id}/diagnostics",
            HttpMethod.GET,
            entity(accountId, null),
            NotificationChannelDiagnosticsResponse.class,
            channel.getId()
        );
        ResponseEntity<String> otherAccountResponse = restTemplate.exchange(
            "/alerts/notification-channels/{id}/diagnostics",
            HttpMethod.GET,
            entity(OTHER_ACCOUNT_ID, null),
            String.class,
            channel.getId()
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().adapterRegistered()).isFalse();
        assertThat(response.getBody().failedCount()).isEqualTo(1);
        assertThat(response.getBody().lastFailureErrorCode()).isEqualTo("HTTP_401");
        assertThat(response.getBody().lastFailureSummary()).contains("token=[redacted]");
        assertThat(response.getBody().lastTestAttemptStatus()).isEqualTo(
            NotificationAttemptStatus.FAILED
        );
        assertThat(response.getBody().lastTestRetryExhausted()).isTrue();
        assertThat(otherAccountResponse.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void verifiedUserResolvesOwnedAccountWhenAccountHeaderIsMissing() {
        ResponseEntity<NotificationChannelResponse> response = restTemplate.exchange(
            "/alerts/notification-channels",
            HttpMethod.POST,
            entity(
                null,
                Map.of(
                    "name",
                    "User scoped email",
                    "channelType",
                    "EMAIL",
                    "config",
                    Map.of("recipients", List.of("ops@example.com"))
                )
            ),
            NotificationChannelResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody().accountId()).isEqualTo(ACCOUNT_ID);
    }

    @Test
    void emailAndTelegramChannelConfigIsValidated() {
        ResponseEntity<NotificationChannelResponse> emailResponse = restTemplate.exchange(
            "/alerts/notification-channels",
            HttpMethod.POST,
            entity(
                ACCOUNT_ID,
                Map.of(
                    "name",
                    "Ops email",
                    "channelType",
                    "EMAIL",
                    "config",
                    Map.of(
                        "recipients",
                        List.of("ops@example.com"),
                        "cc",
                        List.of("lead@example.com"),
                        "fromAlias",
                        "VoltCanary",
                        "subjectPrefix",
                        "[VoltCanary]"
                    ),
                    "credentialsRef",
                    "vault://alerts/email/ops",
                    "enabled",
                    true
                )
            ),
            NotificationChannelResponse.class
        );
        ResponseEntity<String> invalidEmailResponse = restTemplate.exchange(
            "/alerts/notification-channels",
            HttpMethod.POST,
            entity(
                ACCOUNT_ID,
                Map.of(
                    "name",
                    "Bad email",
                    "channelType",
                    "EMAIL",
                    "config",
                    Map.of("recipients", List.of("not-an-email"))
                )
            ),
            String.class
        );
        ResponseEntity<NotificationChannelResponse> telegramResponse = restTemplate.exchange(
            "/alerts/notification-channels",
            HttpMethod.POST,
            entity(
                ACCOUNT_ID,
                Map.of(
                    "name",
                    "Ops Telegram",
                    "channelType",
                    "TELEGRAM",
                    "config",
                    Map.of(
                        "chatId",
                        "-1001234567890",
                        "parseMode",
                        "MarkdownV2",
                        "disableWebPagePreview",
                        true
                    ),
                    "credentialsRef",
                    "vault://alerts/telegram/ops",
                    "enabled",
                    true
                )
            ),
            NotificationChannelResponse.class
        );
        ResponseEntity<String> unsafeTelegramResponse = restTemplate.exchange(
            "/alerts/notification-channels",
            HttpMethod.POST,
            entity(
                ACCOUNT_ID,
                Map.of(
                    "name",
                    "Unsafe Telegram",
                    "channelType",
                    "TELEGRAM",
                    "config",
                    Map.of("chatId", "-1001234567890", "botToken", "secret-value")
                )
            ),
            String.class
        );

        assertThat(emailResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(emailResponse.getBody().config()).containsEntry("fromAlias", "VoltCanary");
        assertThat(invalidEmailResponse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(telegramResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(telegramResponse.getBody().config()).containsEntry("parseMode", "MarkdownV2");
        assertThat(unsafeTelegramResponse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void notificationAttemptsTrackDeliveryStatusAndAreVisibleForAlert() {
        var alert = alertService.handleAnomaly(
            new AnomalyDetectedEvent(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "POWER_SPIKE",
                "MEDIUM",
                30,
                "Notification attempt status test.",
                Instant.parse("2026-05-13T16:15:00Z")
            )
        );
        ResponseEntity<NotificationChannelResponse> createChannelResponse = restTemplate.exchange(
            "/alerts/notification-channels",
            HttpMethod.POST,
            entity(
                ACCOUNT_ID,
                Map.of(
                    "name",
                    "Attempt webhook",
                    "channelType",
                    "WEBHOOK",
                    "config",
                    Map.of("url", "http://127.0.0.1:19999/attempt-webhook"),
                    "credentialsRef",
                    "vault://alerts/webhooks/attempt"
                )
            ),
            NotificationChannelResponse.class
        );
        var channel = notificationChannelRepository
            .findById(createChannelResponse.getBody().id())
            .orElseThrow();

        var pending = notificationAttemptService.createPendingAttempt(
            notificationRequest(alert, UUID.randomUUID(), "ALERT_CREATED"),
            channel
        );
        var retrying = notificationAttemptLeases.markRetrying(
            notificationAttemptLeases
                .claimAttempt(pending.getId(), "test", Duration.ofMinutes(1))
                .orElseThrow(),
            "HTTP_503",
            "Provider unavailable"
        );
        var sent = notificationAttemptLeases.markSent(
            notificationAttemptLeases
                .claimAttempt(retrying.getId(), "test", Duration.ofMinutes(1))
                .orElseThrow(),
            "Accepted by provider"
        );

        ResponseEntity<List<NotificationAttemptResponse>> response = restTemplate.exchange(
            "/alerts/{id}/notification-attempts",
            HttpMethod.GET,
            entity(ACCOUNT_ID, null),
            new ParameterizedTypeReference<>() {},
            alert.getId()
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).hasSize(1);
        NotificationAttemptResponse attempt = response.getBody().getFirst();
        assertThat(attempt.id()).isEqualTo(sent.getId());
        assertThat(attempt.alertId()).isEqualTo(alert.getId());
        assertThat(attempt.channelId()).isEqualTo(channel.getId());
        assertThat(attempt.accountId()).isEqualTo(ACCOUNT_ID);
        assertThat(attempt.channelType()).isEqualTo(NotificationChannelType.WEBHOOK);
        assertThat(attempt.status()).isEqualTo(NotificationAttemptStatus.SENT);
        assertThat(attempt.retryCount()).isEqualTo(1);
        assertThat(attempt.lastErrorCode()).isNull();
        assertThat(attempt.providerResponseSummary()).isEqualTo("Accepted by provider");
        assertThat(attempt.sentAt()).isNotNull();
    }

    @Test
    void notificationAttemptClaimUsesLeaseSoOnlyStaleProcessingWorkIsReplayed() {
        Alert alert = saveAlertWithAccount();
        UUID claimAccountId = UUID.randomUUID();
        ResponseEntity<NotificationChannelResponse> createChannelResponse = restTemplate.exchange(
            "/alerts/notification-channels",
            HttpMethod.POST,
            entity(
                claimAccountId,
                Map.of(
                    "name",
                    "Claim webhook",
                    "channelType",
                    "WEBHOOK",
                    "config",
                    Map.of("url", "http://127.0.0.1:19999/claim-webhook"),
                    "enabled",
                    true
                )
            ),
            NotificationChannelResponse.class
        );
        var channel = notificationChannelRepository
            .findById(createChannelResponse.getBody().id())
            .orElseThrow();
        var pending = notificationAttemptService.createPendingAttempt(
            notificationRequest(alert, UUID.randomUUID(), "ALERT_CREATED"),
            channel
        );

        var firstClaim = notificationAttemptLeases.claimNext("worker-a", Duration.ofMinutes(2), 10);
        var secondClaim = notificationAttemptLeases.claimNext(
            "worker-b",
            Duration.ofMinutes(2),
            10
        );

        assertThat(firstClaim).isPresent();
        assertThat(firstClaim.get().getId()).isEqualTo(pending.getId());
        assertThat(
            notificationAttemptRepository.findById(pending.getId()).orElseThrow().getLockedBy()
        ).isEqualTo("worker-a");
        assertThat(secondClaim).isEmpty();

        var stale = notificationAttemptRepository.findById(pending.getId()).orElseThrow();
        stale.setLockedAt(Instant.now().minus(Duration.ofMinutes(5)));
        notificationAttemptRepository.saveAndFlush(stale);

        var replayClaim = notificationAttemptLeases.claimNext(
            "worker-b",
            Duration.ofMinutes(2),
            10
        );

        assertThat(replayClaim).isPresent();
        assertThat(replayClaim.get().getId()).isEqualTo(pending.getId());
        assertThat(
            notificationAttemptRepository.findById(pending.getId()).orElseThrow().getLockedBy()
        ).isEqualTo("worker-b");
        assertThatThrownBy(() ->
            notificationAttemptLeases.markSent(firstClaim.orElseThrow(), "late acknowledgement")
        ).isInstanceOf(NotificationAttemptLeases.LeaseLost.class);
        var current = notificationAttemptRepository.findById(pending.getId()).orElseThrow();
        assertThat(current.getLockedBy()).isEqualTo("worker-b");
        assertThat(current.getStatus().name()).isEqualTo("PROCESSING");
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void webhookNotificationDeliveryCreatesSentAttempt(boolean configurable) throws Exception {
        AtomicInteger requests = new AtomicInteger();
        AtomicReference<String> requestBody = new AtomicReference<>("");
        AtomicReference<String> idempotencyKey = new AtomicReference<>("");
        webhookServer = HttpServer.create(new InetSocketAddress(0), 0);
        webhookServer.createContext("/alerts", exchange -> {
            requests.incrementAndGet();
            idempotencyKey.set(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
            requestBody.set(
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)
            );
            byte[] response = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(202, response.length);
            try (OutputStream body = exchange.getResponseBody()) {
                body.write(response);
            }
        });
        webhookServer.start();
        String webhookUrl = "http://localhost:" + webhookServer.getAddress().getPort() + "/alerts";
        String ruleId = UUID.randomUUID().toString();
        if (configurable) {
            var preference = restTemplate.exchange(
                "/alerts/notification-preferences",
                HttpMethod.PUT,
                entity(ACCOUNT_ID, Map.of("enabled", true, "configurableRuleAlertsEnabled", true)),
                String.class
            );
            assertThat(preference.getStatusCode()).isEqualTo(HttpStatus.OK);
            var unapproved = restTemplate.exchange(
                "/alerts/notification-channels",
                HttpMethod.POST,
                entity(
                    ACCOUNT_ID,
                    Map.of(
                        "name",
                        "Unapproved for this rule",
                        "channelType",
                        "WEBHOOK",
                        "config",
                        Map.of(
                            "url",
                            webhookUrl,
                            "configurableRuleIds",
                            List.of(UUID.randomUUID().toString())
                        )
                    )
                ),
                NotificationChannelResponse.class
            );
            assertThat(unapproved.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        }

        ResponseEntity<NotificationChannelResponse> createChannelResponse = restTemplate.exchange(
            "/alerts/notification-channels",
            HttpMethod.POST,
            entity(
                ACCOUNT_ID,
                Map.of(
                    "name",
                    "Delivery webhook",
                    "channelType",
                    "WEBHOOK",
                    "config",
                    configurable
                        ? Map.of("url", webhookUrl, "configurableRuleIds", List.of(ruleId))
                        : Map.of("url", webhookUrl),
                    "enabled",
                    true
                )
            ),
            NotificationChannelResponse.class
        );
        Alert alert = saveAlertWithAccount();
        if (configurable) {
            alert.setAlertType("CONFIGURABLE_RULE");
            alert.setRuleId(ruleId);
            alert = alertRepository.saveAndFlush(alert);
        }

        UUID alertEventId = UUID.randomUUID();
        alertNotificationPort.alertCreated(
            notificationRequest(alert, alertEventId, "ALERT_CREATED")
        );

        List<NotificationAttemptResponse> attempts = waitForAttempts(
            alert.getId(),
            NotificationAttemptStatus.SENT
        );
        alertNotificationPort.alertCreated(
            notificationRequest(alert, alertEventId, "ALERT_CREATED")
        );
        deliveryWorker.processAvailable();

        assertThat(requests.get()).isEqualTo(1);
        assertThat(requestBody.get()).contains("\"eventType\":\"ALERT_CREATED\"");
        assertThat(requestBody.get()).contains(
            "\"idempotencyKey\":\"" + idempotencyKey.get() + "\""
        );
        assertThat(requestBody.get()).contains("\"alertId\":\"" + alert.getId());
        assertThat(attempts).hasSize(1);
        assertThat(attempts.getFirst().channelId()).isEqualTo(createChannelResponse.getBody().id());
        assertThat(attempts.getFirst().status()).isEqualTo(NotificationAttemptStatus.SENT);
        assertThat(attempts.getFirst().providerResponseSummary()).isEqualTo("HTTP 202");
        assertThat(idempotencyKey.get()).isEqualTo(
            alertEventId + ":ALERT_CREATED:" + createChannelResponse.getBody().id()
        );
        assertThat(
            notificationAttemptRepository.findByAlertIdOrderByCreatedAtDesc(alert.getId())
        ).hasSize(1);
    }

    @Test
    void webhookDestinationIsRequiredAndInvalidUpdatesPreserveSavedConfig() {
        for (var url : List.of(
            "not-a-url",
            "/relative",
            "ftp://example.invalid/path",
            "http://",
            "https://bad host"
        )) {
            var rejected = restTemplate.exchange(
                "/alerts/notification-channels",
                HttpMethod.POST,
                entity(
                    ACCOUNT_ID,
                    Map.of(
                        "name",
                        "Invalid destination",
                        "channelType",
                        "WEBHOOK",
                        "config",
                        Map.of("url", url)
                    )
                ),
                String.class
            );
            assertThat(rejected.getStatusCode()).as(url).isEqualTo(HttpStatus.BAD_REQUEST);
        }
        var missing = restTemplate.exchange(
            "/alerts/notification-channels",
            HttpMethod.POST,
            entity(ACCOUNT_ID, Map.of("name", "Missing destination", "channelType", "WEBHOOK")),
            String.class
        );
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        var created = restTemplate.exchange(
            "/alerts/notification-channels",
            HttpMethod.POST,
            entity(
                ACCOUNT_ID,
                Map.of(
                    "name",
                    "Local fixture",
                    "channelType",
                    "WEBHOOK",
                    "enabled",
                    false,
                    "config",
                    Map.of("url", "http://127.0.0.1:19999/fixture")
                )
            ),
            NotificationChannelResponse.class
        );
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        var id = created.getBody().id();
        var rejected = restTemplate.exchange(
            "/alerts/notification-channels/" + id,
            HttpMethod.PUT,
            entity(
                ACCOUNT_ID,
                Map.of("name", "Invalid update", "config", Map.of("url", "not-a-url"))
            ),
            String.class
        );
        assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        var saved = notificationChannelRepository.findById(id).orElseThrow();
        assertThat(saved.getName()).isEqualTo("Local fixture");
        assertThat(saved.getConfigJson()).contains("http://127.0.0.1:19999/fixture");
        assertThat(saved.isEnabled()).isFalse();
    }

    private AlertNotificationRequest notificationRequest(
        Alert alert,
        UUID alertEventId,
        String eventType
    ) {
        return AlertNotificationRequest.fromAlert(
            alert,
            alertEventId,
            NotificationEventType.parse(eventType),
            alert.getCreatedAt()
        );
    }

    private Alert saveAlertWithAccount() {
        Alert alert = new Alert();
        alert.setId(UUID.randomUUID());
        alert.setDeviceId(UUID.randomUUID());
        alert.setAccountId(ACCOUNT_ID);
        alert.setSourceEventId(UUID.randomUUID());
        alert.setAnomalyId(UUID.randomUUID());
        alert.setDeduplicationKey("delivery-test:" + alert.getId());
        alert.setAlertType("POWER_SPIKE");
        alert.setTitle("Power spike detected");
        alert.setDescription("Webhook delivery test.");
        alert.setSeverity(AlertSeverity.WARNING);
        alert.setStatus(AlertStatus.OPEN);
        alert.setCreatedAt(Instant.parse("2026-05-13T17:15:00Z"));
        return alertRepository.saveAndFlush(alert);
    }

    private List<NotificationAttemptResponse> waitForAttempts(
        UUID alertId,
        NotificationAttemptStatus status
    ) throws InterruptedException {
        for (int index = 0; index < 40; index++) {
            ResponseEntity<List<NotificationAttemptResponse>> response = restTemplate.exchange(
                "/alerts/{id}/notification-attempts",
                HttpMethod.GET,
                entity(ACCOUNT_ID, null),
                new ParameterizedTypeReference<>() {},
                alertId
            );
            if (
                response.getBody() != null &&
                response
                    .getBody()
                    .stream()
                    .anyMatch(attempt -> status == attempt.status())
            ) {
                return response.getBody();
            }
            Thread.sleep(100);
        }
        return List.of();
    }

    private HttpEntity<Object> entity(UUID accountId, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(
            SignedUserTokens.create(
                OTHER_ACCOUNT_ID.equals(accountId) ? OTHER_ACCOUNT_ID : USER_ID,
                "actor@example.invalid",
                "USER"
            )
        );
        if (accountId != null) {
            headers.set("X-Account-Id", accountId.toString());
        }
        return new HttpEntity<>(body, headers);
    }
}
