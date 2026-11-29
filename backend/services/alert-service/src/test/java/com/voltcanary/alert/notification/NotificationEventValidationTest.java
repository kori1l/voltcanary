package com.voltcanary.alert.notification;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.voltcanary.alert.domain.Alert;
import com.voltcanary.alert.domain.AlertSeverity;
import com.voltcanary.alert.domain.AlertStatus;
import com.voltcanary.alert.notification.application.NotificationAttemptService;
import com.voltcanary.alert.notification.port.AlertNotificationRequest;
import com.voltcanary.alert.notification.repository.NotificationAttemptRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationEventValidationTest {
    @Test
    void unsupportedEventCannotCreateOrReuseADeliveryAttempt() {
        NotificationAttemptRepository attempts = mock(NotificationAttemptRepository.class);
        var service = new NotificationAttemptService(null, attempts, null, null, null, null, null);
        Alert alert = new Alert();
        alert.setId(UUID.randomUUID());
        alert.setSeverity(AlertSeverity.INFO);
        alert.setStatus(AlertStatus.OPEN);
        var request = AlertNotificationRequest.fromAlert(alert, UUID.randomUUID(), "ALERT_TYPO", Instant.now());

        assertThrows(IllegalArgumentException.class, () -> service.createPendingAttempt(request, null));
        verifyNoInteractions(attempts);
    }
}
