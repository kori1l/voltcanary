package com.voltcanary.alert.notification.application;

import com.voltcanary.alert.notification.config.AlertNotificationProperties;
import com.voltcanary.alert.notification.domain.NotificationAttempt;
import com.voltcanary.alert.notification.domain.NotificationAttemptStatus;
import com.voltcanary.alert.notification.domain.NotificationRetryLimits;
import com.voltcanary.alert.notification.domain.NotificationTextLimits;
import com.voltcanary.alert.notification.repository.NotificationAttemptRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Claims attempts for one worker and records a result only while the worker still owns the lease. */
@Service
@RequiredArgsConstructor
public class NotificationAttemptLeases {

    public static final class LeaseLost extends RuntimeException {

        public LeaseLost() {
            super("Notification attempt lease is no longer owned");
        }
    }

    private final NotificationAttemptRepository attemptRepository;
    private final NotificationAttemptMetrics metrics;
    private final AlertNotificationProperties properties;
    private final Clock clock;

    @Transactional
    public Optional<NotificationAttempt> claimNext(
        String workerId,
        Duration leaseDuration,
        int batchSize
    ) {
        Instant now = clock.instant();
        Instant lockExpiredBefore = now.minus(leaseDuration);
        List<NotificationAttempt> candidates = attemptRepository.findClaimCandidates(
            List.of(NotificationAttemptStatus.PENDING, NotificationAttemptStatus.RETRYING),
            NotificationAttemptStatus.PROCESSING,
            now,
            lockExpiredBefore,
            PageRequest.of(0, Math.max(1, batchSize))
        );
        for (NotificationAttempt candidate : candidates) {
            int claimed = attemptRepository.claim(
                candidate.getId(),
                List.of(NotificationAttemptStatus.PENDING, NotificationAttemptStatus.RETRYING),
                NotificationAttemptStatus.PROCESSING,
                now,
                workerId,
                lockExpiredBefore
            );
            if (claimed == 1) {
                return attemptRepository.findById(candidate.getId());
            }
        }
        return Optional.empty();
    }

    @Transactional
    public Optional<NotificationAttempt> claimAttempt(
        UUID attemptId,
        String workerId,
        Duration leaseDuration
    ) {
        Instant now = clock.instant();
        Instant lockExpiredBefore = now.minus(leaseDuration);
        int claimed = attemptRepository.claim(
            attemptId,
            List.of(NotificationAttemptStatus.PENDING, NotificationAttemptStatus.RETRYING),
            NotificationAttemptStatus.PROCESSING,
            now,
            workerId,
            lockExpiredBefore
        );
        if (claimed == 1) {
            return attemptRepository.findById(attemptId);
        }
        return Optional.empty();
    }

    @Transactional
    public NotificationAttempt markRetrying(
        NotificationAttempt expected,
        String errorCode,
        String providerResponseSummary
    ) {
        return markRetrying(expected, errorCode, providerResponseSummary, clock.instant());
    }

    @Transactional
    public NotificationAttempt markRetrying(
        NotificationAttempt expected,
        String errorCode,
        String providerResponseSummary,
        Instant nextAttemptAt
    ) {
        NotificationAttempt attempt = owned(expected);
        attempt.setStatus(NotificationAttemptStatus.RETRYING);
        attempt.setRetryCount(attempt.getRetryCount() + 1);
        attempt.setMaxAttempts(
            Math.max(NotificationRetryLimits.MIN_ATTEMPTS, attempt.getMaxAttempts())
        );
        attempt.setRetryExhausted(false);
        attempt.setLastErrorCode(
            normalize(errorCode, NotificationTextLimits.ERROR_CODE_CHARACTERS)
        );
        attempt.setProviderResponseSummary(
            normalize(providerResponseSummary, NotificationTextLimits.PROVIDER_RESPONSE_CHARACTERS)
        );
        attempt.setNextAttemptAt(nextAttemptAt == null ? clock.instant() : nextAttemptAt);
        clearLease(attempt);
        attempt.setUpdatedAt(clock.instant());
        metrics.recorded(attempt);
        return attempt;
    }

    @Transactional
    public NotificationAttempt markSent(
        NotificationAttempt expected,
        String providerResponseSummary
    ) {
        return markSent(expected, providerResponseSummary, null);
    }

    @Transactional
    public NotificationAttempt markSent(
        NotificationAttempt expected,
        String providerResponseSummary,
        String providerMessageId
    ) {
        NotificationAttempt attempt = owned(expected);
        Instant now = clock.instant();
        attempt.setStatus(NotificationAttemptStatus.SENT);
        attempt.setLastErrorCode(null);
        attempt.setProviderResponseSummary(
            normalize(providerResponseSummary, NotificationTextLimits.PROVIDER_RESPONSE_CHARACTERS)
        );
        attempt.setProviderMessageId(
            normalize(providerMessageId, NotificationTextLimits.PROVIDER_MESSAGE_ID_CHARACTERS)
        );
        attempt.setRetryExhausted(false);
        attempt.setSentAt(now);
        clearLease(attempt);
        attempt.setUpdatedAt(now);
        metrics.recorded(attempt);
        return attempt;
    }

    @Transactional
    public NotificationAttempt markFailed(
        NotificationAttempt expected,
        String errorCode,
        String providerResponseSummary
    ) {
        return markFailed(expected, errorCode, providerResponseSummary, false);
    }

    @Transactional
    public NotificationAttempt markFailed(
        NotificationAttempt expected,
        String errorCode,
        String providerResponseSummary,
        boolean retryExhausted
    ) {
        NotificationAttempt attempt = owned(expected);
        attempt.setStatus(NotificationAttemptStatus.FAILED);
        attempt.setLastErrorCode(
            normalize(errorCode, NotificationTextLimits.ERROR_CODE_CHARACTERS)
        );
        attempt.setProviderResponseSummary(
            normalize(providerResponseSummary, NotificationTextLimits.PROVIDER_RESPONSE_CHARACTERS)
        );
        attempt.setRetryExhausted(retryExhausted);
        clearLease(attempt);
        attempt.setUpdatedAt(clock.instant());
        metrics.recorded(attempt);
        return attempt;
    }

    @Transactional
    public NotificationAttempt markDisabled(
        NotificationAttempt expected,
        String providerResponseSummary
    ) {
        NotificationAttempt attempt = owned(expected);
        attempt.setStatus(NotificationAttemptStatus.DISABLED);
        attempt.setProviderResponseSummary(
            normalize(providerResponseSummary, NotificationTextLimits.PROVIDER_RESPONSE_CHARACTERS)
        );
        attempt.setRetryExhausted(false);
        clearLease(attempt);
        attempt.setUpdatedAt(clock.instant());
        metrics.recorded(attempt);
        return attempt;
    }

    private NotificationAttempt owned(NotificationAttempt expected) {
        String owner = expected.getLockedBy();
        Instant acquiredAt = expected.getLockedAt();
        NotificationAttempt actual = attemptRepository
            .lockCurrent(expected.getId())
            .orElseThrow(LeaseLost::new);
        if (
            actual.getStatus() != NotificationAttemptStatus.PROCESSING ||
            !Objects.equals(actual.getLockedBy(), owner) ||
            !Objects.equals(actual.getLockedAt(), acquiredAt) ||
            actual.getLockedBy() == null ||
            actual.getLockedAt() == null ||
            actual.getLockedAt().isBefore(clock.instant().minus(properties.getLeaseDuration()))
        ) {
            throw new LeaseLost();
        }
        return actual;
    }

    private String normalize(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() > maxLength ? trimmed.substring(0, maxLength) : trimmed;
    }

    private void clearLease(NotificationAttempt attempt) {
        attempt.setLockedAt(null);
        attempt.setLockedBy(null);
    }
}
