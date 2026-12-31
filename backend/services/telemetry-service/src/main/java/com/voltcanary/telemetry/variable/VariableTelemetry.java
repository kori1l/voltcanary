package com.voltcanary.telemetry.variable;

import com.voltcanary.common.events.device.SourceProcessingConfigEvent;
import com.voltcanary.common.events.telemetry.ConfiguredFields;
import com.voltcanary.common.events.telemetry.MeasurementEligibility;
import com.voltcanary.common.events.telemetry.MeasurementsAcceptedEvent;
import com.voltcanary.common.events.telemetry.TelemetryReceivedEvent;
import com.voltcanary.common.web.JdbcDeviceFence;
import com.voltcanary.telemetry.domain.QualityFlag;
import com.voltcanary.telemetry.domain.TelemetryMeasurement;
import com.voltcanary.telemetry.event.TelemetryTopics;
import com.voltcanary.telemetry.producer.TelemetryOutboxService;
import com.voltcanary.telemetry.repository.TelemetryMeasurementRepository;
import com.voltcanary.telemetry.variable.domain.VariableEvaluationStatus;
import com.voltcanary.telemetry.variable.domain.VariableEvaluator;
import com.voltcanary.telemetry.variable.domain.VariableMetricToken;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class VariableTelemetry {

    private static final String ACCEPTED_EVENT_PREFIX = "variables:";
    private static final String ACCEPTED_EVENT_PRODUCER = "telemetry-service";

    private final JdbcDeviceFence fence;
    private final VariableMeasurementStore store;
    private final ProcessingBundles bundles;
    private final TelemetryMeasurementRepository measurements;
    private final TelemetryOutboxService outbox;
    private final VariableEvaluator evaluator;
    private final Clock clock;

    /** Results of all bindings of one event, in the order of the bindings. */
    private record Evaluated(
        List<VariableMeasurementStore.Lineage> lineages,
        List<TelemetryMeasurement> rows,
        List<MeasurementsAcceptedEvent.Measurement> accepted
    ) {}

    public boolean alreadyProcessed(TelemetryReceivedEvent event) {
        // Serialize all configured processing of this source/generation, including duplicate deliveries.
        store.lockSource(event.processingContext().dataSourceId());
        return store.processed(event.eventId());
    }

    /** Runs inside the handler transaction after the legacy input validation/persistence succeeds. */
    public int materialize(
        TelemetryReceivedEvent event,
        SourceProcessingConfigEvent bundle,
        boolean inputAccepted
    ) {
        if (!fence.writable(event.deviceId())) {
            return 0;
        }
        var evaluated = new Evaluated(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        if (inputAccepted && bundle.enabled()) {
            var configured = ConfiguredFields.values(event.metrics());
            for (var binding : bundle.bindings()) {
                evaluate(event, binding, inputs(event, configured, binding), evaluated);
            }
        }
        store.insertLineages(event, bundle, eligibility(event), evaluated.lineages());
        int inserted = measurements.insertAll(event.accountId(), evaluated.rows());
        store.markProcessed(event.eventId(), bundle.dataSourceId());
        if (!evaluated.accepted().isEmpty()) {
            announce(event, bundle, evaluated.accepted());
        }
        return inserted;
    }

    private Map<String, Double> inputs(
        TelemetryReceivedEvent event,
        Map<String, Map<String, Object>> configured,
        SourceProcessingConfigEvent.Binding binding
    ) {
        Map<String, Double> inputs = new LinkedHashMap<>();
        for (var entry : binding.inputPaths().entrySet()) {
            Object value = event.metrics().get(entry.getValue());
            if (value == null && configured.containsKey(entry.getValue())) {
                value = configured.get(entry.getValue()).get("value");
            }
            if (value instanceof Number number) {
                inputs.put(entry.getKey(), number.doubleValue());
            }
        }
        return inputs;
    }

    private void evaluate(
        TelemetryReceivedEvent event,
        SourceProcessingConfigEvent.Binding binding,
        Map<String, Double> inputs,
        Evaluated target
    ) {
        var contract = binding.contract();
        var result = evaluator.evaluate(contract, inputs);
        String token = VariableMetricToken.of(contract.variableId());
        UUID lineage = UUID.nameUUIDFromBytes(
            (event.eventId() + ":" + contract.variableId() + ":" + contract.revision()).getBytes(
                StandardCharsets.UTF_8
            )
        );
        target
            .lineages()
            .add(
                new VariableMeasurementStore.Lineage(
                    lineage,
                    binding,
                    token,
                    bundles.json(inputs),
                    result.status()
                )
            );
        if (result.status() != VariableEvaluationStatus.OK) {
            return;
        }
        target
            .rows()
            .add(
                new TelemetryMeasurement(
                    event.deviceId(),
                    event.sourceId(),
                    event.timestamp(),
                    token,
                    result.value(),
                    result.unit().symbol(),
                    QualityFlag.OK,
                    event.receivedAt(),
                    clock.instant()
                )
            );
        target
            .accepted()
            .add(
                new MeasurementsAcceptedEvent.Measurement(
                    contract.variableId(),
                    contract.revision(),
                    contract.key(),
                    contract.origin(),
                    result.value(),
                    result.unit().symbol(),
                    QualityFlag.OK.name(),
                    lineage
                )
            );
    }

    private void announce(
        TelemetryReceivedEvent event,
        SourceProcessingConfigEvent bundle,
        List<MeasurementsAcceptedEvent.Measurement> accepted
    ) {
        String key = ACCEPTED_EVENT_PREFIX + event.eventId();
        var outgoing = new MeasurementsAcceptedEvent(
            UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)),
            MeasurementsAcceptedEvent.VERSION,
            event.eventId(),
            event.accountId(),
            event.deviceId(),
            bundle.dataSourceId(),
            event.sourceId(),
            event.timestamp(),
            event.receivedAt(),
            event.processingContext(),
            eligibility(event),
            accepted,
            clock.instant(),
            ACCEPTED_EVENT_PRODUCER
        );
        outbox.enqueue(
            key,
            TelemetryTopics.MEASUREMENTS_ACCEPTED_V1,
            event.deviceId().toString(),
            outgoing
        );
    }

    private static MeasurementEligibility eligibility(TelemetryReceivedEvent event) {
        return event.processingContext().historicalImport()
            ? MeasurementEligibility.BACKFILL
            : MeasurementEligibility.LIVE;
    }
}
