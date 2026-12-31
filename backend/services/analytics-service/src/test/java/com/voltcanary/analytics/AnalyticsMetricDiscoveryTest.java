package com.voltcanary.analytics;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.voltcanary.analytics.config.AnalyticsMetricProperties;
import com.voltcanary.analytics.service.*;
import com.voltcanary.analytics.telemetry.*;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class AnalyticsMetricDiscoveryTest {

    private final UUID device = UUID.randomUUID();
    private final Instant end = Instant.parse("2026-12-08T12:00:00Z");
    private final Instant from = Instant.parse("2026-12-07T12:00:00Z");
    private final AnalyticsMetricProperties properties = new AnalyticsMetricProperties();
    private final AnalyticsResourceContext resources = mock(AnalyticsResourceContext.class);
    private final TelemetryClient telemetry = TelemetryClientStubs.answerBatches(
        mock(TelemetryClient.class)
    );
    private final AlertRuleClient rules = mock(AlertRuleClient.class);
    private final AnalyticsPredictionTraceService trace = mock(
        AnalyticsPredictionTraceService.class
    );

    private AnalyticsInputReader reader() {
        when(resources.read(device, from, end)).thenReturn(
            new AnalyticsResourceContext.Context(List.of(), "BUS", null, null, null)
        );
        when(rules.effectiveRules(any(), any())).thenReturn(List.of());
        when(trace.inputHash(any(), any(), any(), any(), any())).thenReturn("input-hash");
        return new AnalyticsInputReader(
            properties,
            resources,
            telemetry,
            rules,
            new AnalyticsMaintenanceTelemetryFilterService(new SimpleMeterRegistry()),
            trace,
            Clock.systemUTC()
        );
    }

    @Test
    void busAndCustomFieldsAreDiscoveredForTheExactWindowWithoutPowerOrBooleanFallback() {
        when(telemetry.metrics(device, from, end)).thenReturn(
            List.of(
                new TelemetryMetricResponse("speedKmh", "km/h", "number", 0, 200, "Speed"),
                new TelemetryMetricResponse("brakePressure", "bar", "number", 0, 20, "Pressure"),
                new TelemetryMetricResponse("ignitionOn", "boolean", "boolean", 0, 1, "Ignition")
            )
        );
        when(telemetry.readings(eq(device), anyString(), eq(from), eq(end))).thenAnswer(call ->
            new TelemetryChartResponse(device, call.getArgument(1), List.of())
        );
        var result = reader().read(device, end);
        assertThat(result.metrics()).containsExactly("brakePressure", "speedKmh");
        assertThat(result.charts())
            .extracting(TelemetryChartResponse::metric)
            .containsExactly("brakePressure", "speedKmh");
        verify(telemetry, never()).readings(eq(device), eq("activePowerW"), any(), any());
        verify(telemetry, never()).readings(eq(device), eq("ignitionOn"), any(), any());
    }

    @Test
    void allDiscoveredMetricsAreReadWithOneRequest() {
        when(telemetry.metrics(device, from, end)).thenReturn(
            IntStream.range(0, 12)
                .mapToObj(index ->
                    new TelemetryMetricResponse("metric" + index, "V", "number", 0, 1, "Metric")
                )
                .toList()
        );
        when(telemetry.readings(eq(device), anyString(), eq(from), eq(end))).thenAnswer(call ->
            new TelemetryChartResponse(device, call.getArgument(1), List.of())
        );
        assertThat(reader().read(device, end).charts()).hasSize(12);
        verify(telemetry, times(1)).readings(anyCollection(), eq(from), eq(end));
    }

    @Test
    void emptyDiscoveryStaysEmpty() {
        when(telemetry.metrics(device, from, end)).thenReturn(List.of());
        var result = reader().read(device, end);
        assertThat(result.metrics()).isEmpty();
        assertThat(result.charts()).isEmpty();
        verify(telemetry, never()).readings(any(), any(), any(), any());
    }

    @Test
    void discoveryFailureDoesNotBecomeEmptyOrPowerData() {
        when(telemetry.metrics(device, from, end)).thenThrow(
            new IllegalStateException("unavailable")
        );
        var reader = reader();
        assertThatThrownBy(() -> reader.read(device, end)).isInstanceOf(
            IllegalStateException.class
        );
        verify(telemetry, never()).readings(any(), any(), any(), any());
    }

    @Test
    void explicitProfilePreservesItsExactMetricOrder() {
        properties.setDefaultMetrics(List.of("speedKmh", "brakePressure"));
        when(telemetry.readings(eq(device), anyString(), eq(from), eq(end))).thenAnswer(call ->
            new TelemetryChartResponse(device, call.getArgument(1), List.of())
        );
        assertThat(reader().read(device, end).metrics()).containsExactly(
            "speedKmh",
            "brakePressure"
        );
        verify(telemetry, never()).metrics(any(), any(), any());
        properties.setDefaultMetrics(null);
        assertThat(properties.getDefaultMetrics()).isEmpty();
    }
}
