package com.voltcanary.alert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.voltcanary.alert.access.AlertAccessService;
import com.voltcanary.alert.domain.Alert;
import com.voltcanary.alert.service.AlertCreationWrites;
import com.voltcanary.alert.service.AlertService;
import com.voltcanary.alert.service.DeviceHistoryDeletion;
import com.voltcanary.common.events.analytics.AnomalyDetectedEvent;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

@ExtendWith(MockitoExtension.class)
class AlertDuplicateInsertTest {

    private static final int INITIAL_AND_REPEATED_ATTEMPT = 2;

    @Mock
    private AlertCreationWrites creation;

    @Mock
    private DeviceHistoryDeletion deletions;

    @Mock
    private AlertAccessService access;

    @InjectMocks
    private AlertService alerts;

    private final AnomalyDetectedEvent event = new AnomalyDetectedEvent(
        UUID.randomUUID(),
        UUID.randomUUID(),
        UUID.randomUUID(),
        "POWER_SPIKE",
        "HIGH",
        80,
        "Duplicate insert regression",
        Instant.now()
    );

    @BeforeEach
    void allowDevice() {
        when(deletions.writable(event.deviceId())).thenReturn(true);
    }

    @Test
    void theLoserOfAParallelInsertReadsTheAlertOfTheWinner() {
        var winner = new Alert();
        when(creation.handleAnomaly(event, null))
            .thenThrow(new DuplicateKeyException("uq_alerts_deduplication_key"))
            .thenReturn(winner);
        assertThat(alerts.handleAnomaly(event)).isSameAs(winner);
    }

    @Test
    void aLastingViolationIsNotHidden() {
        when(creation.handleAnomaly(event, null)).thenThrow(
            new DuplicateKeyException("another constraint")
        );
        assertThatThrownBy(() -> alerts.handleAnomaly(event)).isInstanceOf(
            DuplicateKeyException.class
        );
        verify(creation, times(INITIAL_AND_REPEATED_ATTEMPT)).handleAnomaly(event, null);
    }
}
