package com.voltcanary.analytics.telemetry;

import com.voltcanary.analytics.config.AnalyticsDownstreamProperties;
import com.voltcanary.analytics.config.AnalyticsInternalProperties;
import com.voltcanary.analytics.domain.AnalyticsFailure;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.web.InternalServiceToken;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Component
public class TelemetryClient {

    /** Limits of the batch routes of telemetry-service. */
    public static final int MAX_SERIES_PER_REQUEST = 50;
    public static final int MAX_DEVICES_PER_REQUEST = 100;

    /** Values of the status tag of the failure counters. */
    private static final String NOT_FOUND = "404";
    private static final String SERVER_ERROR = "503";
    private static final String NO_ANSWER = "io";

    private record Meters(String duration, String failures) {}

    private record ReadingsRequest(List<TelemetrySeries> series, Instant from, Instant to) {}

    private record MetricsRequest(List<UUID> deviceIds) {}

    private record DeviceMetrics(UUID deviceId, List<TelemetryMetricResponse> metrics) {}

    private static final Meters FETCH = new Meters(
        "analytics.telemetry.fetch.duration",
        "analytics.telemetry.fetch.failures"
    );
    private static final Meters DISCOVERY = new Meters(
        "analytics.telemetry.metrics.duration",
        "analytics.telemetry.metrics.failures"
    );
    private static final Meters BATCH = new Meters(
        "analytics.telemetry.batch.duration",
        "analytics.telemetry.batch.failures"
    );

    private final RestClient restClient;
    private final MeterRegistry meterRegistry;
    private final String internalServiceToken;
    private final String internalServiceName;

    public TelemetryClient(
        @Qualifier("telemetryRestClientBuilder") RestClient.Builder restClientBuilder,
        AnalyticsDownstreamProperties downstreamProperties,
        AnalyticsInternalProperties internalProperties,
        MeterRegistry meterRegistry
    ) {
        AnalyticsDownstreamProperties.DownstreamService telemetryService =
            downstreamProperties.getTelemetryService();
        this.restClient = restClientBuilder.baseUrl(telemetryService.getBaseUrl()).build();
        this.internalServiceToken = internalProperties.getServiceToken();
        this.internalServiceName = internalProperties.getServiceName();
        this.meterRegistry = meterRegistry;
    }

    public TelemetryChartResponse readings(UUID deviceId, String metric, Instant from, Instant to) {
        return measured(FETCH, Tags.of("metric", metric), () ->
            restClient
                .get()
                .uri(uriBuilder ->
                    uriBuilder
                        .path("/internal/telemetry/devices/{deviceId}/readings")
                        .queryParam("metric", metric)
                        .queryParam("from", from)
                        .queryParam("to", to)
                        .build(deviceId)
                )
                .headers(this::identify)
                .retrieve()
                .onStatus(status -> status.value() == HttpStatus.NOT_FOUND.value(), notFound())
                .body(TelemetryChartResponse.class)
        );
    }

    /**
     * Readings of many series with one request for every {@value #MAX_SERIES_PER_REQUEST} of them.
     * A series that telemetry does not answer is missing in the result.
     */
    public Map<TelemetrySeries, TelemetryChartResponse> readings(
        Collection<TelemetrySeries> series,
        Instant from,
        Instant to
    ) {
        Map<TelemetrySeries, TelemetryChartResponse> found = new HashMap<>();
        for (var chunk : chunks(series, MAX_SERIES_PER_REQUEST)) {
            for (var chart : post(
                "readings",
                new ReadingsRequest(chunk, from, to),
                new ParameterizedTypeReference<List<TelemetryChartResponse>>() {}
            )) {
                found.put(new TelemetrySeries(chart.deviceId(), chart.metric()), chart);
            }
        }
        return found;
    }

    public List<TelemetryMetricResponse> metrics(UUID deviceId, Instant from, Instant to) {
        List<TelemetryMetricResponse> metrics = measured(DISCOVERY, Tags.empty(), () ->
            restClient
                .get()
                .uri(uri -> {
                    var path = uri.path("/internal/telemetry/devices/{deviceId}/metrics");
                    if (from != null) {
                        path.queryParam("from", from);
                    }
                    if (to != null) {
                        path.queryParam("to", to);
                    }
                    return path.build(deviceId);
                })
                .headers(this::identify)
                .retrieve()
                .onStatus(status -> status.value() == HttpStatus.NOT_FOUND.value(), notFound())
                .body(new ParameterizedTypeReference<>() {})
        );
        return metrics == null ? List.of() : metrics;
    }

    /** All stored metrics of many devices, one request for {@value #MAX_DEVICES_PER_REQUEST}. */
    public Map<UUID, List<TelemetryMetricResponse>> metrics(Collection<UUID> devices) {
        Map<UUID, List<TelemetryMetricResponse>> found = new HashMap<>();
        for (var chunk : chunks(devices, MAX_DEVICES_PER_REQUEST)) {
            for (var answer : post(
                "metrics",
                new MetricsRequest(chunk),
                new ParameterizedTypeReference<List<DeviceMetrics>>() {}
            )) {
                found.put(answer.deviceId(), answer.metrics());
            }
        }
        return found;
    }

    private <T> List<T> post(
        String read,
        Object request,
        ParameterizedTypeReference<List<T>> answer
    ) {
        return measured(BATCH, Tags.of("read", read), () -> {
            List<T> body = restClient
                .post()
                .uri("/internal/telemetry/" + read)
                .headers(this::identify)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(answer);
            if (body == null) {
                throw unavailable(null);
            }
            return body;
        });
    }

    private void identify(HttpHeaders headers) {
        headers.set("X-Source-Service", internalServiceName);
        headers.set(InternalServiceToken.HEADER, internalServiceToken);
    }

    private <T> T measured(Meters meters, Tags tags, Supplier<T> request) {
        Timer.Sample sample = Timer.start(meterRegistry);
        String status = "failure";
        try {
            T answer = request.get();
            status = "success";
            return answer;
        } catch (ApplicationFailure exception) {
            meterRegistry
                .counter(meters.failures(), tags.and("status", failedStatus(exception)))
                .increment();
            throw exception;
        } catch (RestClientException exception) {
            boolean serverError =
                exception instanceof RestClientResponseException response &&
                response.getStatusCode().is5xxServerError();
            String cause = serverError ? SERVER_ERROR : NO_ANSWER;
            meterRegistry.counter(meters.failures(), tags.and("status", cause)).increment();
            throw unavailable(exception);
        } finally {
            sample.stop(meterRegistry.timer(meters.duration(), tags.and("status", status)));
        }
    }

    private static String failedStatus(ApplicationFailure failure) {
        return failure.kind() == FailureKind.NOT_FOUND ? NOT_FOUND : SERVER_ERROR;
    }

    private static RestClient.ResponseSpec.ErrorHandler notFound() {
        return (request, response) -> {
            throw new ApplicationFailure(
                AnalyticsFailure.TELEMETRY_NOT_FOUND,
                "Telemetry not found"
            );
        };
    }

    private static ApplicationFailure unavailable(Exception cause) {
        return new ApplicationFailure(
            AnalyticsFailure.TELEMETRY_UNAVAILABLE,
            "Telemetry service unavailable",
            cause
        );
    }

    private static <T> List<List<T>> chunks(Collection<T> items, int size) {
        List<T> all = items.stream().distinct().toList();
        List<List<T>> chunks = new ArrayList<>();
        for (int start = 0; start < all.size(); start += size) {
            chunks.add(all.subList(start, Math.min(all.size(), start + size)));
        }
        return chunks;
    }
}
