package com.voltcanary.device.service;

import com.voltcanary.device.client.DeviceCleanupClient;
import com.voltcanary.device.client.DeviceCleanupClient.Answer;
import com.voltcanary.device.domain.DeviceDeletionParticipant;
import com.voltcanary.device.repository.DeviceDeletionRepository;
import com.voltcanary.device.repository.DeviceDeletionRepository.Unfinished;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Retriable saga. Each participant is idempotent; no transaction spans a network request. */
@Component
@RequiredArgsConstructor
public class DeviceDeletionCoordinator {

    private static final int DELETIONS_PER_RUN = 3;
    private static final long INITIAL_DELAY_MS = 30_000;
    private static final long RUN_INTERVAL_MS = 10_000;
    private static final String PENDING_PREFIX = "Cleanup pending: ";
    private static final String REGISTRY_PENDING = PENDING_PREFIX + "registry";
    private static final String ANALYTICS_BLOCKED =
        "Cleanup blocked: dependent ML datasets or feature snapshots must be removed first";

    private final DeviceDeletionRepository deletions;
    private final DeviceDeletionFinalization finalization;
    private final DeviceCleanupClient cleanup;

    @Scheduled(initialDelay = INITIAL_DELAY_MS, fixedDelay = RUN_INTERVAL_MS)
    public void resume() {
        deletions.oldestUnfinished(DELETIONS_PER_RUN).forEach(this::advance);
    }

    private void advance(Unfinished deletion) {
        String lastError = null;
        for (DeviceDeletionParticipant participant : DeviceDeletionParticipant.values()) {
            if (deletion.completed().contains(participant)) {
                continue;
            }
            Answer answer = complete(participant, deletion);
            if (answer != Answer.COMPLETED) {
                lastError = describe(participant, answer);
            }
        }
        if (deletion.completed().size() < DeviceDeletionParticipant.values().length) {
            deletions.postpone(deletion.device(), lastError);
            return;
        }
        try {
            finalization.complete(deletion.device());
        } catch (RuntimeException failed) {
            deletions.postpone(deletion.device(), REGISTRY_PENDING);
        }
    }

    /** One participant that fails, also while its step is stored, does not stop the others. */
    private Answer complete(DeviceDeletionParticipant participant, Unfinished deletion) {
        try {
            if (participant != DeviceDeletionParticipant.HSL || deletion.usesHsl()) {
                Answer answer = cleanup.request(participant, deletion.device());
                if (answer != Answer.COMPLETED) {
                    return answer;
                }
            }
            deletion.completed().add(participant);
            deletions.saveCompletedSteps(deletion.device(), deletion.completed());
            return Answer.COMPLETED;
        } catch (RuntimeException failed) {
            return Answer.UNAVAILABLE;
        }
    }

    private static String describe(DeviceDeletionParticipant participant, Answer answer) {
        boolean blockedByModels =
            participant == DeviceDeletionParticipant.ANALYTICS && answer == Answer.CONFLICT;
        return blockedByModels ? ANALYTICS_BLOCKED : PENDING_PREFIX + participant.storedName();
    }
}
