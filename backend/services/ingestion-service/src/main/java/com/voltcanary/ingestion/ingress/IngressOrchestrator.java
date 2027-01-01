package com.voltcanary.ingestion.ingress;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.ingestion.adapter.api.SourceRuntimeConfig;
import com.voltcanary.ingestion.adapter.api.TelemetryIngressDispatcher;
import com.voltcanary.ingestion.adapter.http.HttpAdapterRequest;
import com.voltcanary.ingestion.canonical.AdapterType;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.canonical.ProtocolType;
import com.voltcanary.ingestion.canonical.TransportType;
import com.voltcanary.ingestion.config.IngestionProperties;
import com.voltcanary.ingestion.dto.IngestionAcceptedResponse;
import com.voltcanary.ingestion.dto.TelemetryIngestionRequest;
import com.voltcanary.ingestion.pipeline.IngestionResult;
import com.voltcanary.ingestion.pipeline.TelemetryIngestionPipeline;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Collection;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class IngressOrchestrator {

    private final TelemetryIngestionPipeline pipeline;
    private final TelemetryIngressDispatcher ingressDispatcher;
    private final IngestionProperties properties;
    private final MeterRegistry meterRegistry;

    public IngestionAcceptedResponse ingestHttp(
        TelemetryIngestionRequest request,
        String sourceToken,
        String correlationId,
        String clientIp,
        boolean historicalImport
    ) {
        IngestionResult result = dispatch(
            AdapterType.GENERIC_HTTP_PUSH,
            ProtocolType.REST,
            TransportType.HTTP,
            HttpAdapterRequest.class,
            new HttpAdapterRequest(request, sourceToken, correlationId, clientIp, historicalImport),
            null
        );
        if (result.accepted()) {
            return IngestionAcceptedResponse.single(result.message(), 1, 0, result.eventId());
        }
        return IngestionAcceptedResponse.single("duplicate", 0, 1, result.eventId());
    }

    public IngestionAcceptedResponse ingestHttpBatch(
        Collection<TelemetryIngestionRequest> requests,
        String sourceToken,
        String correlationId,
        String clientIp,
        boolean historicalImport
    ) {
        if (requests.size() > properties.getMaxReadingsPerBatch()) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Batch size exceeds configured limit"
            );
        }
        meterRegistry.summary("voltcanary.ingestion.batch.size").record(requests.size());

        // Every request is read before the first one is ingested.
        List<IncomingTelemetryMessage> messages = requests
            .stream()
            .map(request ->
                ingressDispatcher.dispatch(
                    AdapterType.GENERIC_HTTP_PUSH,
                    ProtocolType.REST,
                    TransportType.HTTP,
                    HttpAdapterRequest.class,
                    new HttpAdapterRequest(
                        request,
                        sourceToken,
                        correlationId,
                        clientIp,
                        historicalImport
                    ),
                    null
                )
            )
            .toList();

        var report = new BatchReport();
        for (var message : messages) {
            try {
                report.ingested(pipeline.ingest(message));
            } catch (ApplicationFailure failure) {
                report.rejected(failure.getMessage());
            } catch (ResponseStatusException denied) {
                report.rejected(denied.getReason());
            }
        }
        return report.response();
    }

    public <T> IngestionResult dispatch(
        AdapterType adapterType,
        ProtocolType protocol,
        TransportType transport,
        Class<T> requestType,
        T request,
        SourceRuntimeConfig sourceRuntimeConfig
    ) {
        return pipeline.ingest(
            ingressDispatcher.dispatch(
                adapterType,
                protocol,
                transport,
                requestType,
                request,
                sourceRuntimeConfig
            )
        );
    }
}
