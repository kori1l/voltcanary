package com.voltcanary.device.client;

import com.voltcanary.common.web.InternalServiceToken;
import com.voltcanary.common.web.JacksonRestClients;
import com.voltcanary.device.domain.DeviceDeletionParticipant;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Asks the other services to delete what they keep about a device. */
public class DeviceCleanupClient {

    /** Response bodies are not kept: a remote failure can contain private configuration. */
    public enum Answer {
        COMPLETED,
        CONFLICT,
        UNAVAILABLE,
    }

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(3);

    private final String token;
    private final Map<DeviceDeletionParticipant, RestClient> clients = new EnumMap<>(
        DeviceDeletionParticipant.class
    );

    public DeviceCleanupClient(String token, Map<DeviceDeletionParticipant, String> services) {
        this.token = token;
        services.forEach((participant, url) -> clients.put(participant, client(url)));
    }

    private static RestClient client(String url) {
        var factory = new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build()
        );
        factory.setReadTimeout(READ_TIMEOUT);
        return JacksonRestClients.builder().baseUrl(url).requestFactory(factory).build();
    }

    public Answer request(DeviceDeletionParticipant participant, UUID device) {
        try {
            clients
                .get(participant)
                .post()
                .uri("/internal/device-deletions/{id}", device)
                .header(InternalServiceToken.HEADER, token)
                .retrieve()
                .toBodilessEntity();
            return Answer.COMPLETED;
        } catch (RestClientResponseException refused) {
            return refused.getStatusCode().value() == HttpStatus.CONFLICT.value()
                ? Answer.CONFLICT
                : Answer.UNAVAILABLE;
        } catch (RestClientException unavailable) {
            return Answer.UNAVAILABLE;
        }
    }
}
