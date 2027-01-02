package com.voltcanary.alert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.voltcanary.alert.domain.Alert;
import com.voltcanary.alert.domain.AlertEvent;
import com.voltcanary.alert.domain.AlertEventType;
import com.voltcanary.alert.domain.AlertSuppression;
import com.voltcanary.alert.domain.MaintenanceWindowReadModel;
import com.voltcanary.alert.notification.port.AlertNotificationPort;
import com.voltcanary.alert.repository.AlertEventRepository;
import com.voltcanary.alert.repository.AlertRepository;
import com.voltcanary.alert.repository.AlertSuppressionRepository;
import com.voltcanary.alert.service.AlertEscalationService;
import com.voltcanary.alert.service.AlertMaintenanceSuppressionService;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.alert.AlertStatus;
import com.voltcanary.common.test.SqlStatementCounter;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@Import(SqlStatementCounter.class)
@SpringBootTest(
    properties = {
        "app.kafka.consume-enabled=false",
        "app.kafka.publish-enabled=false",
        "spring.datasource.url=jdbc:h2:mem:alert-statements;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=false",
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.open-in-view=false",
        "spring.flyway.enabled=true",
        "app.alert.authorization.enabled=false",
        "app.alert.escalation.initial-delay-ms=3600000",
        "app.alert.notifications.worker-enabled=false",
        "app.alert.reconciliation.enabled=false",
        "app.maintenance.reconciliation.enabled=false",
    }
)
class AlertStatementCountTest {

    private static final int MANY = 20;
    /** More than two pages of the escalation query. */
    private static final int SEVERAL_PAGES = 250;
    private static final Instant NOW = Instant.parse("2026-05-14T12:00:00Z");
    private static final Instant LONG_AGO = NOW.minusSeconds(86_400);

    @Autowired
    private AlertRepository alerts;

    @Autowired
    private AlertEventRepository events;

    @Autowired
    private AlertSuppressionRepository suppressions;

    @Autowired
    private AlertEscalationService escalation;

    @Autowired
    private AlertMaintenanceSuppressionService maintenance;

    @MockitoBean
    private AlertNotificationPort notifications;

    @BeforeEach
    void clear() {
        events.deleteAll();
        suppressions.deleteAll();
        alerts.deleteAll();
    }

    @Test
    void escalationReadsTheSameNumberOfTimesForOneAndForManyAlerts() throws Exception {
        openAlerts(UUID.randomUUID(), 1);
        long forOne = reads(() -> assertThat(escalation.escalateDueAlerts(NOW)).isEqualTo(1));
        openAlerts(UUID.randomUUID(), MANY);
        long forMany = reads(() -> assertThat(escalation.escalateDueAlerts(NOW)).isEqualTo(MANY));

        assertThat(forMany).isEqualTo(forOne);
    }

    @Test
    void escalationReachesEveryAlertBehindThePageLimitExactlyOnce() {
        openAlerts(UUID.randomUUID(), SEVERAL_PAGES);

        assertThat(escalation.escalateDueAlerts(NOW)).isEqualTo(SEVERAL_PAGES);
        assertThat(escalation.escalateDueAlerts(NOW)).isZero();

        assertThat(events.findAll())
            .hasSize(SEVERAL_PAGES)
            .allSatisfy(event ->
                assertThat(event.getEventType()).isEqualTo(AlertEventType.ESCALATED)
            )
            .extracting(AlertEvent::getAlertId)
            .doesNotHaveDuplicates();
        verify(notifications, times(SEVERAL_PAGES)).alertEscalated(any());
    }

    @Test
    void maintenanceReadsTheSameNumberOfTimesForOneAndForManyAlerts() throws Exception {
        UUID single = UUID.randomUUID();
        openAlerts(single, 1);
        var singleWindow = window(single);
        long forOne = reads(() ->
            assertThat(maintenance.autoResolveOverlappingAlerts(singleWindow)).isEqualTo(1)
        );
        UUID busy = UUID.randomUUID();
        openAlerts(busy, MANY);
        var busyWindow = window(busy);
        long forMany = reads(() ->
            assertThat(maintenance.autoResolveOverlappingAlerts(busyWindow)).isEqualTo(MANY)
        );

        assertThat(forMany).isEqualTo(forOne);
        assertThat(alerts.findAll()).allSatisfy(alert ->
            assertThat(alert.getStatus()).isEqualTo(AlertStatus.RESOLVED)
        );
        assertThat(suppressions.findAll())
            .hasSize(MANY + 1)
            .extracting(AlertSuppression::getAlertId)
            .doesNotHaveDuplicates();
    }

    /** Every alert has its own event and its own delivery, so only the reads can stay constant. */
    private static long reads(SqlStatementCounter.Operation operation) throws Exception {
        List<String> statements = SqlStatementCounter.statementsOf(operation);
        long reads = statements
            .stream()
            .filter(sql -> sql.startsWith("select"))
            .count();
        assertThat(reads).isPositive();
        return reads;
    }

    private void openAlerts(UUID device, int count) {
        alerts.saveAll(
            IntStream.range(0, count)
                .mapToObj(index -> alert(device, LONG_AGO.plusSeconds(index)))
                .toList()
        );
    }

    private static Alert alert(UUID device, Instant createdAt) {
        Alert alert = new Alert();
        alert.setId(UUID.randomUUID());
        alert.setDeviceId(device);
        alert.setSourceEventId(UUID.randomUUID());
        alert.setAlertType("POWER_SPIKE");
        alert.setDeduplicationKey(alert.getId().toString());
        alert.setTitle("Power spike detected");
        alert.setDescription("Synthetic");
        alert.setSeverity(AlertSeverity.WARNING);
        alert.setStatus(AlertStatus.OPEN);
        alert.setCreatedAt(createdAt);
        return alert;
    }

    private static MaintenanceWindowReadModel window(UUID device) {
        MaintenanceWindowReadModel window = new MaintenanceWindowReadModel();
        window.setMaintenanceWindowId(UUID.randomUUID());
        window.setDeviceId(device);
        window.setStartAt(LONG_AGO.minusSeconds(60));
        window.setEndAt(NOW);
        window.setSuppressAlerts(true);
        window.setVersion(1);
        return window;
    }
}
