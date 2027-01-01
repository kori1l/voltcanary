package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.domain.LatestTelemetryEvidence;
import com.voltcanary.aiagent.domain.LatestTelemetryEvidence.Availability;
import com.voltcanary.aiagent.domain.LatestTelemetryEvidence.Freshness;
import com.voltcanary.aiagent.port.PrimaryTelemetryReads;
import com.voltcanary.aiagent.service.LatestTelemetryRead;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

class LatestTelemetryReadTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final PrimaryTelemetryReads owner = mock(PrimaryTelemetryReads.class);
    private final UUID device = UUID.randomUUID();
    private final Instant now = Instant.parse("2026-12-08T00:00:00Z");
    private final LatestTelemetryRead read = new LatestTelemetryRead(
        owner,
        Clock.fixed(now, ZoneOffset.UTC)
    );
    private final Map<String, Object> parameters = Map.of(
        "deviceId",
        device.toString(),
        "metric",
        "activePowerW"
    );

    @BeforeEach
    void catalogue() throws Exception {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        when(owner.metrics(device, "Bearer owner")).thenReturn(
            mapper.readTree("[{\"name\":\"activePowerW\",\"unit\":\"W\"}]")
        );
    }

    @AfterEach
    void resetLocale() {
        LocaleContextHolder.resetLocaleContext();
    }

    private ObjectNode observation(Instant timestamp) {
        var result = mapper
            .createObjectNode()
            .put("deviceId", device.toString())
            .put("timestamp", timestamp.toString());
        result.putObject("readings").put("activePowerW", 0.0);
        return result;
    }

    @Test
    void measuredZeroAndOwnerTimeAreReturnedInDurableHumanAndStructuredResults() throws Exception {
        Instant recorded = now.minusSeconds(60);
        when(owner.latest(device, "activePowerW", "Bearer owner")).thenReturn(
            observation(recorded)
        );
        var result = read.read(parameters, "Bearer owner");
        var evidence = (LatestTelemetryEvidence) result.get("latestTelemetry");
        assertThat(evidence.status()).isEqualTo(Availability.AVAILABLE);
        assertThat(evidence.value()).isEqualTo(0.0);
        assertThat(evidence.unit()).isEqualTo("W");
        assertThat(evidence.observedAt()).isEqualTo(recorded);
        assertThat(evidence.asOf()).isEqualTo(now);
        assertThat(evidence.ageSeconds()).isEqualTo(60);
        assertThat(evidence.freshness()).isEqualTo(Freshness.FRESH);
        assertThat(result.get("summary").toString()).contains(
            "0.0 W",
            recorded.toString(),
            now.toString()
        );
        assertThat(mapper.writeValueAsString(result)).contains(
            "\"AVAILABLE\"",
            "\"FRESH\"",
            "\"value\":0.0"
        );
    }

    @Test
    void exactFreshnessBoundaryOldEvidenceAndFutureClockSkewRemainExplicit() {
        var times = List.of(
            now.minusSeconds(600),
            now.minusSeconds(600).minusNanos(1),
            now.minusSeconds(86400),
            now.plusNanos(1)
        );
        var expected = List.of(Freshness.FRESH, Freshness.STALE, Freshness.STALE, Freshness.FUTURE);
        for (int index = 0; index < times.size(); index++) {
            when(owner.latest(device, "activePowerW", "Bearer owner")).thenReturn(
                observation(times.get(index))
            );
            var evidence = (LatestTelemetryEvidence) read
                .read(parameters, "Bearer owner")
                .get("latestTelemetry");
            assertThat(evidence.freshness()).isEqualTo(expected.get(index));
            assertThat(evidence.observedAt()).isEqualTo(times.get(index));
        }
    }

    @Test
    void noPersistedMetricsDoNotFabricateAValueOrObservationTime() {
        when(owner.metrics(device, "Bearer owner")).thenReturn(mapper.createArrayNode());
        var evidence = (LatestTelemetryEvidence) read
            .read(Map.of("deviceId", device.toString()), "Bearer owner")
            .get("latestTelemetry");
        assertThat(evidence.status()).isEqualTo(Availability.NO_DATA);
        assertThat(evidence.value()).isNull();
        assertThat(evidence.observedAt()).isNull();
        assertThat(evidence.freshness()).isNull();
        assertThat(evidence.asOf()).isEqualTo(now);
        verify(owner, never()).latest(any(), anyString(), anyString());
    }

    @Test
    void inventedNamesAndOwnerDenialNeverBecomeNoDataOrSuccessfulEvidence() {
        assertThatThrownBy(() ->
            read.read(
                Map.of("deviceId", device.toString(), "metric", "ACTIVE_POWER"),
                "Bearer owner"
            )
        ).isInstanceOf(IllegalArgumentException.class);
        when(owner.metrics(device, "Bearer owner")).thenThrow(
            AiAgentFailure.ACTIVE_ACCOUNT_REQUIRED.because("unavailable")
        );
        assertThatThrownBy(() -> read.read(parameters, "Bearer owner")).isInstanceOf(
            ApplicationFailure.class
        );
        verify(owner, never()).latest(any(), anyString(), anyString());
    }

    @Test
    void wrongDeviceMalformedValuesAndMissingTimesAreRejected() {
        var wrongDevice = observation(now).put("deviceId", UUID.randomUUID().toString());
        var wrongValue = observation(now);
        wrongValue.withObject("/readings").put("activePowerW", "0");
        var missingTime = observation(now);
        missingTime.remove("timestamp");
        var nonFinite = observation(now);
        nonFinite.withObject("/readings").put("activePowerW", Double.NaN);
        for (var invalid : List.of(wrongDevice, wrongValue, missingTime, nonFinite)) {
            when(owner.latest(device, "activePowerW", "Bearer owner")).thenReturn(invalid);
            assertThatThrownBy(() -> read.read(parameters, "Bearer owner")).isInstanceOf(
                IllegalArgumentException.class
            );
        }
    }

    @Test
    void aMeasuredSpeedIsExplainedInWordsWithoutClaimingAnOldReadingIsCurrent() throws Exception {
        when(owner.metrics(device, "Bearer owner")).thenReturn(
            mapper.readTree("[{\"name\":\"speedKmh\",\"unit\":\"km/h\"}]")
        );
        assertThat(speedSummary(0, now)).startsWith("The vehicle is standing still now.");
        assertThat(speedSummary(12.5, now)).startsWith("The vehicle is moving now.");
        var old = now.minusSeconds(86400);
        assertThat(speedSummary(0, old)).startsWith("The vehicle was standing still");
        assertThat(speedSummary(12.5, old)).startsWith("The vehicle was moving");
        assertThat(speedSummary(0, now.plusSeconds(60))).startsWith("As of");
    }

    private String speedSummary(double speed, Instant measured) {
        var value = observation(measured);
        value.putObject("readings").put("speedKmh", speed);
        when(owner.latest(device, "speedKmh", "Bearer owner")).thenReturn(value);
        return read
            .read(Map.of("deviceId", device.toString(), "metric", "speedKmh"), "Bearer owner")
            .get("summary")
            .toString();
    }
}
