package com.voltcanary.alert.notification.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.alert.domain.Alert;
import com.voltcanary.alert.notification.config.AlertNotificationProperties;
import com.voltcanary.alert.notification.domain.NotificationAttempt;
import com.voltcanary.alert.notification.domain.NotificationAttemptStatus;
import com.voltcanary.alert.notification.domain.NotificationChannel;
import com.voltcanary.alert.notification.domain.NotificationEventType;
import com.voltcanary.alert.notification.domain.NotificationRetryLimits;
import com.voltcanary.alert.notification.domain.NotificationTextLimits;
import com.voltcanary.alert.notification.dto.NotificationAttemptResponse;
import com.voltcanary.alert.notification.port.AlertNotificationRequest;
import com.voltcanary.alert.notification.repository.NotificationAttemptRepository;
import com.voltcanary.alert.repository.AlertRepository;
import com.voltcanary.alert.service.AlertAccessService;
import com.voltcanary.common.security.UserRole;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class NotificationAttemptService {

    public static final class LeaseLost extends RuntimeException {

        public LeaseLost() {
            super("Notification attempt lease is no longer owned");
        }
    }

    private final EntityManager entityManager;

    private final NotificationAttemptRepository attemptRepository;
    private final AlertRepository alertRepository;
    private final AlertAccessService alertAccessService;
    private final MeterRegistry meterRegistry;
    private final AlertNotificationProperties properties;
    private final ObjectMapper objectMapper;

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NEVER)
    public List<NotificationAttemptResponse> listForAlert(
        UUID alertId,
        String userId,
        UserRole role,
        String correlationId
    ) {
        Alert alert = loadAlert(alertId);
        alertAccessService.requireReadAccess(alert.getDeviceId(), userId, role, correlationId);
        return attemptRepository
            .findByAlertIdOrderByCreatedAtDesc(alertId)
            .stream()
            .map(this::toResponse)
            .toList();
    }

    @Transactional
    public NotificationAttempt createPendingAttempt(
        AlertNotificationRequest request,
        NotificationChannel channel
    ) {
        NotificationEventType normalizedEventType = java.util.Objects.requireNonNull(
            request.eventType(),
            "eventType is required"
        );
        String idempotencyKey = idempotencyKey(request.idempotencyKey(), channel.getId());
        Optional<NotificationAttempt> existing = attemptRepository.findByIdempotencyKey(
            idempotencyKey
        );
        if (existing.isPresent()) {
            return existing.get();
        }
        Instant now = Instant.now();
        NotificationAttempt attempt = new NotificationAttempt();
        attempt.setId(UUID.randomUUID());
        attempt.setAlertId(request.alertId());
        attempt.setChannelId(channel.getId());
        attempt.setAccountId(channel.getAccountId());
        attempt.setChannelType(channel.getChannelType());
        attempt.setDeliveryEventType(normalizedEventType);
        attempt.setIdempotencyKey(idempotencyKey);
        attempt.setStatus(
            channel.isEnabled()
                ? NotificationAttemptStatus.PENDING
                : NotificationAttemptStatus.DISABLED
        );
        attempt.setRetryCount(0);
        attempt.setMaxAttempts(properties.getMaxAttempts());
        attempt.setRetryExhausted(false);
        attempt.setNextAttemptAt(now);
        attempt.setCreatedAt(now);
        attempt.setUpdatedAt(now);
        NotificationAttempt saved = attemptRepository.save(attempt);
        recordAttempt(saved);
        return saved;
    }

    @Transactional
    public NotificationAttempt createTestAttempt(
        NotificationChannel channel,
        Map<String, Object> sample
    ) {
        Instant now = Instant.now();
        NotificationAttempt attempt = new NotificationAttempt();
        attempt.setId(UUID.randomUUID());
        attempt.setAlertId(null);
        attempt.setChannelId(channel.getId());
        attempt.setAccountId(channel.getAccountId());
        attempt.setChannelType(channel.getChannelType());
        attempt.setDeliveryEventType(NotificationEventType.NOTIFICATION_TEST);
        attempt.setIdempotencyKey("notification-test:" + channel.getId() + ":" + attempt.getId());
        attempt.setStatus(
            channel.isEnabled()
                ? NotificationAttemptStatus.PENDING
                : NotificationAttemptStatus.DISABLED
        );
        attempt.setRetryCount(0);
        attempt.setMaxAttempts(properties.getMaxAttempts());
        attempt.setRetryExhausted(false);
        attempt.setRequestPayloadJson(writePayload(sample));
        attempt.setNextAttemptAt(now);
        attempt.setCreatedAt(now);
        attempt.setUpdatedAt(now);
        NotificationAttempt saved = attemptRepository.save(attempt);
        recordAttempt(saved);
        return saved;
    }

    public boolean openingSent(NotificationAttempt recovery, Instant channelUpdatedAt) {
        return attemptRepository.existsByAlertIdAndChannelIdAndDeliveryEventTypeAndStatusAndCreatedAtGreaterThanEqual(
            recovery.getAlertId(), recovery.getChannelId(), NotificationEventType.ALERT_CREATED,
            NotificationAttemptStatus.SENT, channelUpdatedAt
        );
    }

    @Transactional
    public Optional<NotificationAttempt> claimNext(
        String workerId,
        Duration leaseDuration,
        int batchSize
    ) {
        Instant now = Instant.now();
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
        Instant now = Instant.now();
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
        return markRetrying(expected, errorCode, providerResponseSummary, Instant.now());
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
        attempt.setNextAttemptAt(nextAttemptAt == null ? Instant.now() : nextAttemptAt);
        clearLease(attempt);
        attempt.setUpdatedAt(Instant.now());
        recordAttempt(attempt);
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
        Instant now = Instant.now();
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
        recordAttempt(attempt);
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
        attempt.setUpdatedAt(Instant.now());
        recordAttempt(attempt);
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
        attempt.setUpdatedAt(Instant.now());
        recordAttempt(attempt);
        return attempt;
    }

    @Transactional(readOnly = true)
    public NotificationAttempt get(UUID attemptId) {
        return loadAttempt(attemptId);
    }

    private NotificationAttempt owned(NotificationAttempt expected) {
        String owner = expected.getLockedBy();
        Instant acquiredAt = expected.getLockedAt();
        NotificationAttempt actual = attemptRepository
            .lockById(expected.getId())
            .orElseThrow(LeaseLost::new);
        entityManager.refresh(actual);
        if (
            actual.getStatus() != NotificationAttemptStatus.PROCESSING ||
            !Objects.equals(actual.getLockedBy(), owner) ||
            !Objects.equals(actual.getLockedAt(), acquiredAt) ||
            actual.getLockedBy() == null ||
            actual.getLockedAt() == null ||
            actual.getLockedAt().isBefore(Instant.now().minus(properties.getLeaseDuration()))
        ) throw new LeaseLost();
        return actual;
    }

    private Alert loadAlert(UUID alertId) {
        return alertRepository
            .findById(alertId)
            .orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Alert not found")
            );
    }

    private NotificationAttempt loadAttempt(UUID attemptId) {
        return attemptRepository
            .findById(attemptId)
            .orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification attempt not found")
            );
    }

    private void recordAttempt(NotificationAttempt attempt) {
        meterRegistry
            .counter(
                "alert.notifications.attempts",
                "status",
                attempt.getStatus().name(),
                "channelType",
                attempt.getChannelType()
            )
            .increment();
    }

    private String normalize(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() > maxLength ? trimmed.substring(0, maxLength) : trimmed;
    }

    private String idempotencyKey(String requestIdempotencyKey, UUID channelId) {
        return requestIdempotencyKey + ":" + channelId;
    }

    private String writePayload(Map<String, Object> sample) {
        try {
            return objectMapper.writeValueAsString(sample == null ? Map.of() : sample);
        } catch (JsonProcessingException exception) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Invalid notification test payload",
                exception
            );
        }
    }

    private void clearLease(NotificationAttempt attempt) {
        attempt.setLockedAt(null);
        attempt.setLockedBy(null);
    }

    public NotificationAttemptResponse toResponse(NotificationAttempt attempt) {
        return new NotificationAttemptResponse(
            attempt.getId(),
            attempt.getAlertId(),
            attempt.getChannelId(),
            attempt.getAccountId(),
            attempt.getChannelType(),
            attempt.getDeliveryEventType(),
            attempt.getStatus(),
            attempt.getRetryCount(),
            Math.max(NotificationRetryLimits.MIN_ATTEMPTS, attempt.getMaxAttempts()),
            attempt.getNextAttemptAt(),
            attempt.isRetryExhausted(),
            attempt.getLastErrorCode(),
            attempt.getProviderResponseSummary(),
            attempt.getProviderMessageId(),
            attempt.getCreatedAt(),
            attempt.getUpdatedAt(),
            attempt.getSentAt()
        );
    }
}
