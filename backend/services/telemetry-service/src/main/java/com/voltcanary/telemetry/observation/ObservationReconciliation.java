package com.voltcanary.telemetry.observation;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Bounded stored-input recovery; schema arrival never authorizes a new source or substitutes a revision. */
@Component
@RequiredArgsConstructor
public class ObservationReconciliation {

    private static final int INITIAL_RECONCILE_DELAY_MS = 5000;
    private static final int MAX_RECOVERY_EVENTS = 20;
    private static final Duration RECOVERY_RETRY_DELAY = Duration.ofSeconds(5);
    private final JdbcTemplate jdbc;
    private final ObservationCapture capture;
    private final ObservationCaptureProperties properties;
    private final Clock clock;

    @Scheduled(
        fixedDelayString = "${app.observations.reconcile-delay:5s}",
        initialDelay = INITIAL_RECONCILE_DELAY_MS
    )
    public void reconcile() {
        if (!properties.isEnabled()) {
            return;
        }
        for (UUID id : jdbc.queryForList(
            "SELECT event_id FROM cfg_observation_input WHERE status=? AND retry_after<=CURRENT_TIMESTAMP ORDER BY retry_after,event_id LIMIT ?",
            UUID.class,
            ObservationInputStatus.PENDING.name(),
            MAX_RECOVERY_EVENTS
        )) {
            try {
                capture.retry(id);
            } catch (RuntimeException failure) {
                LoggerFactory.getLogger(getClass()).warn(
                    "Observation recovery held eventId={} code={}",
                    id,
                    failure instanceof ObservationCaptureUnavailable unavailable
                        ? unavailable.code()
                        : ObservationFailureCode.OBSERVATION_STORAGE_UNAVAILABLE
                );
            } finally {
                jdbc.update(
                    "UPDATE cfg_observation_input SET retry_after=? WHERE event_id=? AND status=?",
                    Timestamp.from(clock.instant().plus(RECOVERY_RETRY_DELAY)),
                    id,
                    ObservationInputStatus.PENDING.name()
                );
            }
        }
    }
}
