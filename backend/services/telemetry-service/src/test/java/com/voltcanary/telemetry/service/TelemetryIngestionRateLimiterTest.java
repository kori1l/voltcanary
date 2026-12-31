package com.voltcanary.telemetry.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.telemetry.config.TelemetryValidationProperties;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TelemetryIngestionRateLimiterTest {

    @Test
    void limitsEventsPerDeviceWithinMinuteWindow() {
        TelemetryValidationProperties properties = new TelemetryValidationProperties();
        properties.setMaxEventsPerDevicePerMinute(2);
        TelemetryIngestionRateLimiter limiter = new TelemetryIngestionRateLimiter(
            properties,
            Optional.empty(),
            Clock.systemUTC()
        );
        UUID deviceId = UUID.randomUUID();

        assertThat(limiter.allow(deviceId)).isTrue();
        assertThat(limiter.allow(deviceId)).isTrue();
        assertThat(limiter.allow(deviceId)).isFalse();
    }
}
