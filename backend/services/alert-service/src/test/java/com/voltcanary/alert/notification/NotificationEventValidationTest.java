package com.voltcanary.alert.notification;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.alert.notification.application.NotificationAttemptService;
import com.voltcanary.alert.notification.port.AlertNotificationRequest;
import com.voltcanary.alert.notification.repository.NotificationAttemptRepository;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class NotificationEventValidationTest {

    @Test
    void unsupportedEventCannotCreateOrReuseADeliveryAttempt() {
        NotificationAttemptRepository attempts = mock(NotificationAttemptRepository.class);
        var service = new NotificationAttemptService(attempts, null, null, null, null, null, null);
        var mapper = new ObjectMapper().findAndRegisterModules();
        var failure = assertThrows(JsonMappingException.class, () -> {
            var request = mapper.readValue(
                "{\"eventType\":\"ALERT_TYPO\"}",
                AlertNotificationRequest.class
            );
            service.createPendingAttempt(request, null);
        });
        Assertions.assertTrue(failure.getMessage().contains("ALERT_TYPO"));
        verifyNoInteractions(attempts);
    }
}
