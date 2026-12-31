package com.voltcanary.alert.notification.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.alert.access.AlertAccessService;
import com.voltcanary.alert.domain.Alert;
import com.voltcanary.alert.domain.AlertFailure;
import com.voltcanary.alert.notification.config.AlertNotificationProperties;
import com.voltcanary.alert.notification.domain.NotificationAttempt;
import com.voltcanary.alert.notification.domain.NotificationAttemptStatus;
import com.voltcanary.alert.notification.domain.NotificationChannel;
import com.voltcanary.alert.notification.domain.NotificationEventType;
import com.voltcanary.alert.notification.domain.NotificationRetryLimits;
import com.voltcanary.alert.notification.dto.NotificationAttemptResponse;
import com.voltcanary.alert.notification.port.AlertNotificationRequest;
import com.voltcanary.alert.notification.repository.NotificationAttemptRepository;
import com.voltcanary.alert.repository.AlertRepository;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.security.UserRole;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class NotificationAttemptService {

    private final NotificationAttemptRepository attemptRepository;
    private final AlertRepository alertRepository;
    private final AlertAccessService alertAccessService;
    private final NotificationAttemptMetrics metrics;
    private final AlertNotificationProperties properties;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Transactional(propagation = Propagation.NEVER)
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
        NotificationEventType normalizedEventType = Objects.requireNonNull(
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
        Instant now = clock.instant();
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
        metrics.recorded(saved);
        return saved;
    }

    @Transactional
    public NotificationAttempt createTestAttempt(
        NotificationChannel channel,
        Map<String, Object> sample
    ) {
        Instant now = clock.instant();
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
        metrics.recorded(saved);
        return saved;
    }

    public boolean openingSent(NotificationAttempt recovery, Instant channelUpdatedAt) {
        return attemptRepository.existsByAlertIdAndChannelIdAndDeliveryEventTypeAndStatusAndCreatedAtGreaterThanEqual(
            recovery.getAlertId(),
            recovery.getChannelId(),
            NotificationEventType.ALERT_CREATED,
            NotificationAttemptStatus.SENT,
            channelUpdatedAt
        );
    }

    @Transactional(readOnly = true)
    public NotificationAttempt get(UUID attemptId) {
        return loadAttempt(attemptId);
    }

    private Alert loadAlert(UUID alertId) {
        return alertRepository
            .findById(alertId)
            .orElseThrow(() ->
                new ApplicationFailure(AlertFailure.ALERT_NOT_FOUND, "Alert not found")
            );
    }

    private NotificationAttempt loadAttempt(UUID attemptId) {
        return attemptRepository
            .findById(attemptId)
            .orElseThrow(() ->
                new ApplicationFailure(
                    AlertFailure.NOTIFICATION_ATTEMPT_NOT_FOUND,
                    "Notification attempt not found"
                )
            );
    }

    private String idempotencyKey(String requestIdempotencyKey, UUID channelId) {
        return requestIdempotencyKey + ":" + channelId;
    }

    private String writePayload(Map<String, Object> sample) {
        try {
            return objectMapper.writeValueAsString(sample == null ? Map.of() : sample);
        } catch (JsonProcessingException exception) {
            throw new ApplicationFailure(
                AlertFailure.NOTIFICATION_TEST_INVALID,
                "Invalid notification test payload",
                exception
            );
        }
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
