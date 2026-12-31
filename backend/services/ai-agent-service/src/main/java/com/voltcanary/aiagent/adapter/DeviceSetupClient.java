package com.voltcanary.aiagent.adapter;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/** Creation of devices and their data sources at the device service. */
@RequiredArgsConstructor
public final class DeviceSetupClient {

    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    private static final Set<Integer> SOURCE_REFUSALS = Set.of(
        HttpStatus.BAD_REQUEST.value(),
        HttpStatus.FORBIDDEN.value(),
        HttpStatus.CONFLICT.value()
    );
    private static final ParameterizedTypeReference<Map<String, Object>> RECEIPT =
        new ParameterizedTypeReference<>() {};

    private final RestClient devices;

    public Map<String, Object> create(
        Map<String, Object> device,
        String authorization,
        String key
    ) {
        return identified(
            devices
                .post()
                .uri("/devices")
                .header("Authorization", authorization)
                .header(IDEMPOTENCY_HEADER, key)
                .body(device)
                .retrieve()
                .body(RECEIPT),
            "Missing created device identity"
        );
    }

    /** An empty result means no committed creation. */
    public Optional<Map<String, Object>> creationReceipt(
        Map<String, Object> device,
        String authorization,
        String key
    ) {
        Map<String, Object> created;
        try {
            created = devices
                .post()
                .uri("/devices/creation-receipts/lookup")
                .header("Authorization", authorization)
                .header(IDEMPOTENCY_HEADER, key)
                .body(device)
                .retrieve()
                .body(RECEIPT);
        } catch (HttpClientErrorException.Conflict definite) {
            throw definite;
        } catch (RestClientResponseException unreadable) {
            // A denied or failed read proves nothing about the original write.
            throw new IllegalStateException("Creation receipt is unavailable", unreadable);
        }
        return created == null
            ? Optional.empty()
            : Optional.of(identified(created, "Missing created device identity"));
    }

    /** An empty result means that the device service refused the source. */
    public Optional<Map<String, Object>> addSource(
        Object deviceId,
        Map<?, ?> source,
        String authorization,
        String key
    ) {
        Map<String, Object> saved;
        try {
            saved = devices
                .post()
                .uri("/devices/{id}/data-sources", deviceId)
                .header("Authorization", authorization)
                .header(IDEMPOTENCY_HEADER, key)
                .body(source)
                .retrieve()
                .body(RECEIPT);
        } catch (RestClientResponseException refused) {
            if (!SOURCE_REFUSALS.contains(refused.getStatusCode().value())) {
                throw refused;
            }
            return Optional.empty();
        }
        return Optional.of(identified(saved, "Missing created source identity"));
    }

    private static Map<String, Object> identified(Map<String, Object> resource, String failure) {
        if (resource == null || resource.get("id") == null) {
            throw new IllegalStateException(failure);
        }
        return resource;
    }
}
