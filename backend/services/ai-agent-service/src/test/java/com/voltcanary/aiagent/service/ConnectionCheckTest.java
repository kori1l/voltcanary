package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.voltcanary.aiagent.adapter.PrimaryTelemetryHttpReads;
import com.voltcanary.aiagent.domain.ConnectionState;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.common.events.telemetry.ObservationClock;
import com.voltcanary.common.web.JacksonRestClients;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;

class ConnectionCheckTest {

    private static final String AUTHORIZATION = "Bearer fixture";
    private static final Instant NOW = Instant.parse("2026-12-30T10:00:00Z");
    private static final Duration RECENT = Duration.ofSeconds(5);
    private static final Duration OLD = Duration.ofHours(2);
    private final UUID device = UUID.randomUUID();
    private final UUID source = UUID.randomUUID();
    private final MockRestServiceServer server;
    private final ConnectionCheck check;

    ConnectionCheckTest() {
        var builder = JacksonRestClients.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        var client = builder.build();
        check = new ConnectionCheck(
            client,
            new PrimaryTelemetryHttpReads(client),
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void savedSettingsAreNotAConnection() {
        source("API", "DISABLED");
        evidence(device, source, "[]");
        assertThat(state(check.read(device, AUTHORIZATION))).isEqualTo(
            ConnectionState.SETTINGS_REQUIRED.name()
        );
    }

    @Test
    void offlineSourceKeepsWaitingAndLaterReadingConfirmsIt() {
        source("API", "ACTIVE");
        evidence(device, source, "[]");
        source("API", "ACTIVE");
        evidence(device, source, reading(RECENT, ObservationClock.SOURCE));
        assertThat(state(check.read(device, AUTHORIZATION))).isEqualTo(
            ConnectionState.WAITING_FOR_READING.name()
        );
        var connected = check.read(device, AUTHORIZATION);
        assertThat(state(connected)).isEqualTo(ConnectionState.RECEIVING.name());
        assertThat(connected.get("summary").toString()).contains(
            "temperature",
            "5.1",
            "C",
            NOW.minus(RECENT).toString()
        );
    }

    @Test
    void oldReadingIsStaleAndPlatformTimeIsNamed() {
        source("API", "ACTIVE");
        evidence(device, source, reading(OLD, ObservationClock.POLL));
        var result = check.read(device, AUTHORIZATION);
        assertThat(state(result)).isEqualTo(ConnectionState.STALE.name());
        assertThat(result.get("summary").toString()).contains(
            AssistantMessages.CONNECTION_READING_PLATFORM_TIME.text().formatted(
                "temperature",
                "5.1",
                "C",
                NOW.minus(OLD)
            )
        );
    }

    @Test
    void simulatedReadingsAreNeverPresentedAsEquipment() {
        source("SIMULATOR", "ACTIVE");
        evidence(device, source, reading(RECENT, ObservationClock.SOURCE));
        var result = check.read(device, AUTHORIZATION);
        assertThat(result.get("summary").toString())
            .contains(AssistantMessages.CONNECTION_SIMULATED.text())
            .doesNotContain(AssistantMessages.CONNECTION_RECEIVING.text());
    }

    @Test
    void evidenceOfAnotherDeviceOrSourceIsRejected() {
        source("API", "ACTIVE");
        evidence(UUID.randomUUID(), source, reading(RECENT, ObservationClock.SOURCE));
        source("API", "ACTIVE");
        evidence(device, UUID.randomUUID(), reading(RECENT, ObservationClock.SOURCE));
        assertThatThrownBy(() -> check.read(device, AUTHORIZATION)).isInstanceOf(
            IllegalStateException.class
        );
        assertThatThrownBy(() -> check.read(device, AUTHORIZATION)).isInstanceOf(
            IllegalStateException.class
        );
    }

    @Test
    void rejectsPreviousRevisionAndDoesNotConfirmFutureObservations() {
        source("API", "ACTIVE");
        evidence(device, source, reading(RECENT, ObservationClock.POLL), "2");
        source("API", "ACTIVE");
        evidence(device, source, reading(RECENT.negated(), ObservationClock.POLL));
        assertThatThrownBy(() -> check.read(device, AUTHORIZATION)).isInstanceOf(
            IllegalStateException.class
        );
        assertThat(state(check.read(device, AUTHORIZATION))).isEqualTo(
            ConnectionState.WAITING_FOR_READING.name()
        );
    }

    @SuppressWarnings("unchecked")
    private static Object state(Map<String, Object> result) {
        return ((List<Map<String, Object>>) result.get("connections")).getFirst().get("state");
    }

    private void source(String type, String status) {
        server.expect(requestTo("/devices/" + device + "/data-sources")).andRespond(
            withSuccess(
                """
                [{"id":"%s","sourceType":"%s","protocol":"REST","externalId":"room-1","configVersion":"3","status":"%s"}]
                """.formatted(source, type, status),
                MediaType.APPLICATION_JSON
            )
        );
    }

    private void evidence(UUID owner, UUID origin, String readings) {
        evidence(owner, origin, readings, "3");
    }

    private void evidence(UUID owner, UUID origin, String readings, String version) {
        server
            .expect(
                requestTo(
                    "/telemetry/devices/" +
                        device +
                        "/sources/" +
                        source +
                        "/evidence?configVersion=3"
                )
            )
            .andRespond(
                withSuccess(
                    "{\"deviceId\":\"%s\",\"dataSourceId\":\"%s\",\"configVersion\":\"%s\",\"readings\":%s}".formatted(
                        owner,
                        origin,
                        version,
                        readings
                    ),
                    MediaType.APPLICATION_JSON
                )
            );
    }

    private static String reading(Duration age, ObservationClock clock) {
        return """
        [{"metric":"temperature","value":5.1,"unit":"C","recordedAt":"%s","clock":"%s"}]
        """.formatted(NOW.minus(age), clock);
    }
}
