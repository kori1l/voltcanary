package com.voltcanary.simulator.runner;

import com.voltcanary.simulator.domain.SimulationProtocol;
import com.voltcanary.simulator.domain.SimulationRun;
import com.voltcanary.simulator.generator.SimulationContext;
import com.voltcanary.simulator.generator.SimulationGeneratorSelection;
import com.voltcanary.simulator.sender.TelemetrySenderRegistry;
import com.voltcanary.simulator.yaml.SimulationConfigModel;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Generates the next point of a run and sends it to the ingestion entry of its protocol. */
@Component
@RequiredArgsConstructor
class SimulationTelemetry {

    private final SimulationGeneratorSelection generator;
    private final TelemetrySenderRegistry senders;
    private final MeterRegistry meters;
    private final Clock clock;

    /** Returns false when the generator has no point for this moment. */
    boolean sendPoint(
        SimulationRun run,
        long number,
        SimulationConfigModel model,
        String sourceToken
    ) {
        var context = new SimulationContext(
            run.getId(),
            run.getDeviceId(),
            run.getDataSourceId(),
            model.sourceId(),
            run.getStartedAt(),
            clock.instant(),
            number,
            model
        );
        var point = generator.forProfile(model.profile()).next(context);
        if (point.isEmpty()) {
            return false;
        }
        senders.senderFor(model.protocol()).send(point.get(), sourceToken);
        meters
            .counter("simulator_points_generated_total", "protocol", model.protocol().name())
            .increment();
        return true;
    }

    void countSendError(SimulationProtocol protocol) {
        meters
            .counter(
                protocol == SimulationProtocol.MQTT
                    ? "simulator_mqtt_publish_errors_total"
                    : "simulator_http_send_errors_total"
            )
            .increment();
    }

    void forget(UUID runId) {
        generator.release(runId);
    }
}
