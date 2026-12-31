package com.voltcanary.device.service;

import com.voltcanary.common.web.JacksonRestClients;
import com.voltcanary.device.domain.DeviceDeletionParticipant;
import com.voltcanary.device.repository.DeviceDeletionRepository;
import com.voltcanary.device.repository.DeviceDeletionRepository.Unfinished;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/** Retriable saga. Each participant is idempotent; no transaction spans a network request. */
public class DeviceDeletionCoordinator {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(3);
    private static final int DELETIONS_PER_RUN = 3;
    private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Service-Token";
    private static final String PENDING_PREFIX = "Cleanup pending: ";
    private static final String REGISTRY_PENDING = PENDING_PREFIX + "registry";
    private static final String ANALYTICS_BLOCKED =
        "Cleanup blocked: dependent ML datasets or feature snapshots must be removed first";

    private final DeviceDeletionFinalization finalization;
    private final DeviceDeletionRepository deletions;
    private final String token;
    private final Map<DeviceDeletionParticipant, RestClient> clients = new EnumMap<>(
        DeviceDeletionParticipant.class
    );

    public DeviceDeletionCoordinator(
        DeviceDeletionRepository deletions,
        DeviceDeletionFinalization finalization,
        String token,
        String telemetry,
        String analytics,
        String alerts,
        String simulator,
        String hsl
    ) {
        this.deletions = deletions;
        this.finalization = finalization;
        this.token = token;
        clients.put(DeviceDeletionParticipant.SIMULATOR, client(simulator));
        clients.put(DeviceDeletionParticipant.HSL, client(hsl));
        clients.put(DeviceDeletionParticipant.TELEMETRY, client(telemetry));
        clients.put(DeviceDeletionParticipant.ANALYTICS, client(analytics));
        clients.put(DeviceDeletionParticipant.ALERTS, client(alerts));
    }

    private static RestClient client(String url) {
        var factory = new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build()
        );
        factory.setReadTimeout(READ_TIMEOUT);
        return JacksonRestClients.builder().baseUrl(url).requestFactory(factory).build();
    }

    @Scheduled(initialDelay = 30000, fixedDelay = 10000)
    public void resume() {
        deletions.oldestUnfinished(DELETIONS_PER_RUN).forEach(this::advance);
    }

    private void advance(Unfinished deletion) {
        String lastError = null;
        for (DeviceDeletionParticipant participant : clients.keySet()) {
            if (deletion.completed().contains(participant)) {
                continue;
            }
            try {
                if (participant != DeviceDeletionParticipant.HSL || deletion.usesHsl()) {
                    requestCleanup(participant, deletion.device());
                }
                deletion.completed().add(participant);
                deletions.saveCompletedSteps(deletion.device(), deletion.completed());
            } catch (RuntimeException unavailable) {
                lastError = describe(participant, unavailable);
            }
        }
        if (deletion.completed().size() < clients.size()) {
            deletions.postpone(deletion.device(), lastError);
            return;
        }
        try {
            finalization.complete(deletion.device());
        } catch (RuntimeException failed) {
            deletions.postpone(deletion.device(), REGISTRY_PENDING);
        }
    }

    private void requestCleanup(DeviceDeletionParticipant participant, UUID device) {
        clients
            .get(participant)
            .post()
            .uri("/internal/device-deletions/{id}", device)
            .header(INTERNAL_TOKEN_HEADER, token)
            .retrieve()
            .toBodilessEntity();
    }

    /** Response bodies are not stored: a remote failure can contain private configuration. */
    private static String describe(
        DeviceDeletionParticipant participant,
        RuntimeException unavailable
    ) {
        boolean blockedByModels =
            participant == DeviceDeletionParticipant.ANALYTICS &&
            unavailable instanceof RestClientResponseException response &&
            response.getStatusCode().value() == HttpStatus.CONFLICT.value();
        return blockedByModels ? ANALYTICS_BLOCKED : PENDING_PREFIX + participant.storedName();
    }
}
