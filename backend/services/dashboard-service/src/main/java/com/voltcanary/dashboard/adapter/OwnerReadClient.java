package com.voltcanary.dashboard.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.web.InternalServiceToken;
import com.voltcanary.dashboard.config.DashboardReadProperties;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

/** Sends one bounded read to an evidence owner and returns its JSON object or a typed failure. */
final class OwnerReadClient {

    private static final String USER_HEADER = "X-User-Id";

    private final DashboardReadProperties properties;
    private final ObjectMapper mapper;
    private final HttpClient client;

    OwnerReadClient(DashboardReadProperties properties, ObjectMapper mapper) {
        this.properties = properties;
        this.mapper = mapper;
        this.client = HttpClient.newBuilder().connectTimeout(properties.timeout()).build();
    }

    JsonNode read(
        URI base,
        String path,
        OwnerRefusal refusal,
        String authorization,
        JsonNode body
    ) {
        return read(base, path, refusal, authorization, body, null);
    }

    /** @param user sent to an owner that takes the reader from a header; otherwise null */
    JsonNode read(
        URI base,
        String path,
        OwnerRefusal refusal,
        String authorization,
        JsonNode body,
        UUID user
    ) {
        var request = HttpRequest.newBuilder(base.resolve(path))
            .timeout(properties.timeout())
            .header(HttpHeaders.AUTHORIZATION, authorization)
            .header(InternalServiceToken.HEADER, properties.internalServiceToken())
            .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        if (user != null) {
            request.header(USER_HEADER, user.toString());
        }
        try {
            var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != HttpStatus.OK.value()) {
                throw refusal.of(response.statusCode());
            }
            JsonNode result = mapper.readTree(response.body());
            if (result == null || !result.isObject()) {
                throw new DashboardFailure(
                    DashboardFailureCode.INVALID_READ_RESPONSE,
                    "Invalid evidence owner response"
                );
            }
            return result;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new DashboardFailure(
                DashboardFailureCode.READ_TIMEOUT,
                "Evidence read was interrupted or exceeded its budget"
            );
        } catch (IOException exception) {
            throw OwnerRefusal.unavailable();
        }
    }
}
