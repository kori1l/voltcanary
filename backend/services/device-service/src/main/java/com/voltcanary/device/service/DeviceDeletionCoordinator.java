package com.voltcanary.device.service;

import com.voltcanary.device.domain.DeviceDeletionParticipant;
import com.voltcanary.device.domain.DeviceDeletionStatus;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/** Retriable saga. Each participant is idempotent; no transaction spans a network request. */
public class DeviceDeletionCoordinator {

    private static final int DELETIONS_PER_POLL = 3;
    private static final long INITIAL_DELAY_MILLIS = 30_000;
    private static final long POLL_DELAY_MILLIS = 10_000;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(3);
    private static final String HSL_SOURCE_PREFIX = "hsl-";
    private static final String PENDING_ERROR_PREFIX = "Cleanup pending: ";
    private static final String REGISTRY_PENDING_ERROR = PENDING_ERROR_PREFIX + "registry";
    private static final String ML_DEPENDENCY_ERROR =
        "Cleanup blocked: dependent ML datasets or feature snapshots must be removed first";

    private final DeviceDeletionFinalization finalization;
    private final JdbcTemplate jdbc;
    private final String token;
    private final List<Participant> participants;

    private record Participant(DeviceDeletionParticipant kind, RestClient client) {}

    public DeviceDeletionCoordinator(
        JdbcTemplate jdbc,
        DeviceDeletionFinalization finalization,
        String token,
        String telemetry,
        String analytics,
        String alerts,
        String simulator,
        String hsl
    ) {
        this.jdbc = jdbc;
        this.finalization = finalization;
        this.token = token;
        participants = List.of(
            participant(DeviceDeletionParticipant.SIMULATOR, simulator),
            participant(DeviceDeletionParticipant.HSL, hsl),
            participant(DeviceDeletionParticipant.TELEMETRY, telemetry),
            participant(DeviceDeletionParticipant.ANALYTICS, analytics),
            participant(DeviceDeletionParticipant.ALERTS, alerts)
        );
    }

    private Participant participant(DeviceDeletionParticipant kind, String url) {
        var factory = new JdkClientHttpRequestFactory(
            java.net.http.HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build()
        );
        factory.setReadTimeout(READ_TIMEOUT);
        return new Participant(
            kind,
            com.voltcanary.common.web.JacksonRestClients.builder()
                .baseUrl(url)
                .requestFactory(factory)
                .build()
        );
    }

    @Scheduled(initialDelay = INITIAL_DELAY_MILLIS, fixedDelay = POLL_DELAY_MILLIS)
    public void resume() {
        for (Map<String, Object> row : jdbc.queryForList(
            "select device_id,completed_steps,source_ids_json from device_deletions where status<>? order by updated_at limit ?",
            DeviceDeletionStatus.COMPLETED.name(),
            DELETIONS_PER_POLL
        )) {
            UUID device = (UUID) row.get("device_id");
            Set<DeviceDeletionParticipant> steps = DeviceDeletionParticipant.parseSteps(
                String.valueOf(row.get("completed_steps"))
            );
            String error = null;
            for (Participant participant : participants) {
                if (steps.contains(participant.kind())) continue;
                try {
                    if (
                        participant.kind() != DeviceDeletionParticipant.HSL ||
                        String.valueOf(row.get("source_ids_json")).contains(HSL_SOURCE_PREFIX)
                    ) {
                        participant
                            .client()
                            .post()
                            .uri("/internal/device-deletions/{id}", device)
                            .header("X-Internal-Service-Token", token)
                            .retrieve()
                            .toBodilessEntity();
                    }
                    steps.add(participant.kind());
                    jdbc.update(
                        "update device_deletions set completed_steps=?,updated_at=CURRENT_TIMESTAMP where device_id=?",
                        DeviceDeletionParticipant.formatSteps(steps),
                        device
                    );
                } catch (RuntimeException unavailable) {
                    // Do not persist response bodies: a remote failure can contain private configuration.
                    error = blockedByMlData(participant.kind(), unavailable)
                        ? ML_DEPENDENCY_ERROR
                        : PENDING_ERROR_PREFIX + participant.kind().wireName();
                }
            }
            if (steps.size() == participants.size()) {
                try {
                    finalization.complete(device);
                } catch (RuntimeException failed) {
                    postpone(device, REGISTRY_PENDING_ERROR);
                }
                continue;
            }
            postpone(device, error);
        }
    }

    private static boolean blockedByMlData(
        DeviceDeletionParticipant participant,
        RuntimeException failure
    ) {
        return (
            participant == DeviceDeletionParticipant.ANALYTICS &&
            failure instanceof RestClientResponseException response &&
            response.getStatusCode().isSameCodeAs(HttpStatus.CONFLICT)
        );
    }

    /** Moves an unfinished deletion behind the others, so that failing rows cannot fill every poll. */
    private void postpone(UUID device, String error) {
        jdbc.update(
            "update device_deletions set last_error=?,updated_at=CURRENT_TIMESTAMP where device_id=? and status=?",
            error,
            device,
            DeviceDeletionStatus.PENDING.name()
        );
    }
}
