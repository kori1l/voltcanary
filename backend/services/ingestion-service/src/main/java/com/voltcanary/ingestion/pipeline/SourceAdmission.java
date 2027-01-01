package com.voltcanary.ingestion.pipeline;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.telemetry.ProcessingContext;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.failure.IngestionFailure;
import com.voltcanary.ingestion.source.ResolvedSource;
import com.voltcanary.ingestion.source.SourceBindingPins;
import com.voltcanary.ingestion.source.SourceProcessingProjection;
import com.voltcanary.ingestion.source.SourceResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Finds the source of a reading and fixes the revisions that the reading is processed with. */
@Component
@RequiredArgsConstructor
class SourceAdmission {

    private final SourceResolver sources;
    private final SourceProcessingProjection processing;

    AdmittedSource admit(IncomingTelemetryMessage message) {
        boolean positioned = message.sourcePosition() != null;
        if (positioned && !authenticatedLive(message)) {
            throw new ApplicationFailure(
                IngestionFailure.SOURCE_POSITION_NOT_ALLOWED,
                "Source position requires authenticated live ingestion"
            );
        }
        ResolvedSource source = sources.resolve(message);
        Long adapterVersion = message.origin().adapterVersion();
        if (adapterVersion != null && adapterVersion != source.configVersion()) {
            throw new ApplicationFailure(
                IngestionFailure.SOURCE_CONFIGURATION_CHANGED,
                "Source configuration changed during sampling"
            );
        }
        var schemaPin = SourceBindingPins.pin(source);
        if (positioned && schemaPin == null) {
            throw new ApplicationFailure(
                IngestionFailure.SOURCE_POSITION_NOT_ALLOWED,
                "Source position requires a live bound source"
            );
        }
        return new AdmittedSource(source, schemaPin, processingContext(source, message));
    }

    private static boolean authenticatedLive(IncomingTelemetryMessage message) {
        return (
            !message.historicalImport() &&
            message.sourceToken() != null &&
            !message.sourceToken().isBlank()
        );
    }

    private ProcessingContext processingContext(
        ResolvedSource source,
        IncomingTelemetryMessage message
    ) {
        ProcessingContext live = processing.pin(source);
        if (live == null || !message.historicalImport()) {
            return live;
        }
        return new ProcessingContext(
            live.dataSourceId(),
            live.generation(),
            live.digest(),
            live.inputSchemaVersion(),
            true
        );
    }
}
