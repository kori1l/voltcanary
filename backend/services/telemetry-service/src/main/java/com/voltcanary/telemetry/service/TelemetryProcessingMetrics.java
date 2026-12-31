package com.voltcanary.telemetry.service;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Counters and latency of the telemetry input path. */
@Component
@RequiredArgsConstructor
public class TelemetryProcessingMetrics {

    private final MeterRegistry meterRegistry;

    public Timer.Sample start() {
        return Timer.start(meterRegistry);
    }

    public void stop(Timer.Sample sample, String outcome) {
        sample.stop(
            Timer.builder("voltcanary.telemetry.processing")
                .description("Telemetry event processing latency")
                .tag("outcome", outcome)
                .register(meterRegistry)
        );
    }

    public void event(String metric, String outcome) {
        meterRegistry
            .counter("voltcanary.telemetry.events", "metric", metric, "outcome", outcome)
            .increment();
    }

    public void insertedRows(int rows) {
        meterRegistry.counter("voltcanary.telemetry.rows", "outcome", "inserted").increment(rows);
    }
}
