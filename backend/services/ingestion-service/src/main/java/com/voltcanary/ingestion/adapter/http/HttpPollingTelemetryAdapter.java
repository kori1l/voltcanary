package com.voltcanary.ingestion.adapter.http;

import com.voltcanary.common.business.source.ConnectorProfile;
import com.voltcanary.ingestion.adapter.api.AdapterCapabilities;
import com.voltcanary.ingestion.adapter.api.AdapterCapability;
import com.voltcanary.ingestion.adapter.api.AdapterFailure;
import com.voltcanary.ingestion.adapter.api.AdapterManifest;
import com.voltcanary.ingestion.adapter.api.ConnectorAddressPolicy;
import com.voltcanary.ingestion.adapter.api.PollingTelemetryAdapter;
import com.voltcanary.ingestion.adapter.api.SourceRuntimeConfig;
import com.voltcanary.ingestion.canonical.AdapterType;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.canonical.ProtocolType;
import com.voltcanary.ingestion.canonical.TelemetryOrigin;
import com.voltcanary.ingestion.canonical.TransportType;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpTimeoutException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class HttpPollingTelemetryAdapter implements PollingTelemetryAdapter {

    private static final AdapterManifest MANIFEST = new AdapterManifest(
        "generic-http-polling",
        AdapterType.GENERIC_HTTP_POLLING,
        "Generic HTTP Polling",
        TransportType.HTTP,
        ProtocolType.HTTP,
        AdapterCapabilities.of(AdapterCapability.POLLING),
        "v1"
    );

    private final HttpClient httpClient;
    private final CredentialProvider credentialProvider;
    private final HttpPollingResponseMapper responseMapper;
    private final ConnectorAddressPolicy addresses;

    @Override
    public AdapterManifest manifest() {
        return MANIFEST;
    }

    @Override
    public List<IncomingTelemetryMessage> poll(SourceRuntimeConfig sourceRuntimeConfig) {
        HttpPollingAdapterConfig config = HttpPollingAdapterConfig.from(sourceRuntimeConfig);
        addresses.require(config.endpoint().getHost());
        HttpRequest request = request(sourceRuntimeConfig, config);
        var exchange = httpClient.sendAsync(request, info -> new PollingBodySubscriber());
        try {
            var response = exchange.get(config.timeout().toNanos(), TimeUnit.NANOSECONDS);
            var status = HttpStatusCode.valueOf(response.statusCode());
            if (!status.is2xxSuccessful()) {
                boolean denied =
                    status == HttpStatus.UNAUTHORIZED || status == HttpStatus.FORBIDDEN;
                throw new AdapterFailure(
                    denied
                        ? AdapterFailure.Code.ACCESS_DENIED
                        : AdapterFailure.Code.ENDPOINT_REJECTED,
                    null
                );
            }
            return List.of(
                responseMapper.map(
                    sourceRuntimeConfig,
                    response.body(),
                    response.statusCode(),
                    config.endpoint(),
                    origin(config.endpoint())
                )
            );
        } catch (TimeoutException exception) {
            exchange.cancel(true);
            throw new AdapterFailure(AdapterFailure.Code.TIMEOUT, exception);
        } catch (ExecutionException exception) {
            if (exception.getCause() instanceof AdapterFailure failure) {
                throw failure;
            }
            var code =
                exception.getCause() instanceof HttpTimeoutException
                    ? AdapterFailure.Code.TIMEOUT
                    : AdapterFailure.Code.OPERATION_FAILED;
            throw new AdapterFailure(code, exception);
        } catch (InterruptedException exception) {
            exchange.cancel(true);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("HTTP polling request interrupted", exception);
        }
    }

    private HttpRequest request(
        SourceRuntimeConfig sourceRuntimeConfig,
        HttpPollingAdapterConfig config
    ) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(config.endpoint()).timeout(
            config.timeout()
        );
        if (config.method() == ConnectorProfile.Method.POST) {
            builder.POST(HttpRequest.BodyPublishers.ofString(config.requestBody()));
        } else {
            builder.GET();
        }
        config.headers().forEach(builder::header);
        for (Map.Entry<String, String> entry : config.credentialHeaders().entrySet()) {
            String credentialName = entry.getValue();
            String credentialReference = sourceRuntimeConfig
                .credentialReferences()
                .get(credentialName);
            if (credentialReference == null || credentialReference.isBlank()) {
                throw new IllegalArgumentException(
                    "Missing credential reference " + credentialName
                );
            }
            String credential = credentialProvider
                .resolve(
                    credentialReference,
                    new CredentialProvider.Access(
                        sourceRuntimeConfig.accountId(),
                        sourceRuntimeConfig.dataSourceId(),
                        config.endpoint()
                    )
                )
                .filter(value -> !value.isBlank())
                .orElseThrow(SecurityException::new);
            builder.header(entry.getKey(), credential);
        }
        return builder.build();
    }

    private TelemetryOrigin origin(URI endpoint) {
        return new TelemetryOrigin(
            MANIFEST.adapterType(),
            MANIFEST.protocol(),
            MANIFEST.transport(),
            MANIFEST.adapterId(),
            Map.of("endpointHost", endpoint.getHost() == null ? "" : endpoint.getHost())
        );
    }
}
