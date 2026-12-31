package com.voltcanary.ingestion.source;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.ingestion.failure.IngestionFailure;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import org.springframework.http.HttpStatus;

/** Authenticated cache-miss recovery; never forward the device's raw source token. */
public class SourceRegistryLookup {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(3);
    private static final int MAX_RESPONSE_CHARACTERS = 65_536;
    private static final long MIN_CONFIG_REVISION = 1L;

    private final ObjectMapper mapper;
    private final String baseUrl;
    private final String serviceToken;
    private final HttpClient client = HttpClient.newBuilder()
        .connectTimeout(CONNECT_TIMEOUT)
        .build();

    public SourceRegistryLookup(ObjectMapper mapper, String baseUrl, String serviceToken) {
        this.mapper = mapper.copy().enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS);
        this.baseUrl = baseUrl.replaceAll("/$", "");
        this.serviceToken = serviceToken;
    }

    public Optional<InternalDataSourceResponse> tokenPrefix(String prefix) {
        return read("by-token-prefix/", prefix);
    }

    public Optional<InternalDataSourceResponse> externalId(String id) {
        return read("by-external-id/", id);
    }

    private Optional<InternalDataSourceResponse> read(String route, String value) {
        try {
            var request = HttpRequest.newBuilder(
                URI.create(
                    baseUrl +
                        "/internal/data-sources/" +
                        route +
                        URLEncoder.encode(value, StandardCharsets.UTF_8)
                )
            )
                .timeout(REQUEST_TIMEOUT)
                .header("X-Internal-Service-Token", serviceToken)
                .GET()
                .build();
            var response = client.send(
                request,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );
            if (response.statusCode() == HttpStatus.NOT_FOUND.value()) {
                return Optional.empty();
            }
            if (
                response.statusCode() != HttpStatus.OK.value() ||
                response.body().length() > MAX_RESPONSE_CHARACTERS
            ) {
                throw new ApplicationFailure(
                    IngestionFailure.SOURCE_REGISTRY_UNAVAILABLE,
                    "Source registry unavailable"
                );
            }
            var source = mapper.readValue(response.body(), InternalDataSourceResponse.class);
            if (source.configVersion() < MIN_CONFIG_REVISION) {
                throw new ApplicationFailure(
                    IngestionFailure.SOURCE_REGISTRY_UNAVAILABLE,
                    "Source registry configuration revision unavailable"
                );
            }
            return Optional.of(source);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ApplicationFailure(
                IngestionFailure.SOURCE_REGISTRY_UNAVAILABLE,
                "Source registry unavailable"
            );
        } catch (IOException unavailable) {
            throw new ApplicationFailure(
                IngestionFailure.SOURCE_REGISTRY_UNAVAILABLE,
                "Source registry unavailable"
            );
        }
    }
}
