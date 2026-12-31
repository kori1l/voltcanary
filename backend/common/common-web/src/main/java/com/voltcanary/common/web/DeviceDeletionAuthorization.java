package com.voltcanary.common.web;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

/** Participants read the authoritative deletion receipt, never a caller-supplied policy. */
public final class DeviceDeletionAuthorization {

    /** The deletion coordinator waits for this state of every participant. */
    public enum CleanupStatus {
        COMPLETED,
    }

    private final String token;
    private final RestClient devices;

    public DeviceDeletionAuthorization(String deviceUrl, String token) {
        this.token = token;
        var factory = new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build()
        );
        factory.setReadTimeout(Duration.ofSeconds(5));
        devices = RestClient.builder().baseUrl(deviceUrl).requestFactory(factory).build();
    }

    public record Deletion(boolean purge, List<UUID> sourceIds) {}

    public Deletion requireDeletion(UUID deviceId, String suppliedToken) {
        if (!InternalServiceToken.matches(token, suppliedToken)) {
            throw new ResponseStatusException(
                HttpStatus.UNAUTHORIZED,
                "Internal authorization required"
            );
        }
        Map<?, ?> receipt = devices
            .get()
            .uri("/internal/device-deletions/{id}", deviceId)
            .header(InternalServiceToken.HEADER, token)
            .retrieve()
            .body(Map.class);
        if (
            receipt == null ||
            !deviceId.toString().equals(String.valueOf(receipt.get("deviceId"))) ||
            !(receipt.get("deleteHistory") instanceof Boolean) ||
            !(receipt.get("sourceIds") instanceof List<?>)
        ) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Deletion receipt required");
        }
        var sourceIds =
            receipt.get("sourceIds") instanceof List<?> ids
                ? ids
                      .stream()
                      .map(id -> UUID.fromString(String.valueOf(id)))
                      .toList()
                : List.<UUID>of();
        return new Deletion(Boolean.TRUE.equals(receipt.get("deleteHistory")), sourceIds);
    }
}
