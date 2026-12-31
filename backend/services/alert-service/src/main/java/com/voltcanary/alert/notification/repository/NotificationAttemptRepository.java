package com.voltcanary.alert.notification.repository;

import com.voltcanary.alert.notification.domain.NotificationAttempt;
import com.voltcanary.alert.notification.domain.NotificationAttemptStatus;
import com.voltcanary.alert.notification.domain.NotificationEventType;
import com.voltcanary.alert.repository.ManagedRows;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationAttemptRepository
    extends JpaRepository<NotificationAttempt, UUID>, ManagedRows
{
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select attempt from NotificationAttempt attempt where attempt.id=:id")
    Optional<NotificationAttempt> lockById(@Param("id") UUID id);

    default Optional<NotificationAttempt> lockCurrent(UUID id) {
        Optional<NotificationAttempt> attempt = lockById(id);
        attempt.ifPresent(this::refresh);
        return attempt;
    }

    List<NotificationAttempt> findByAlertIdOrderByCreatedAtDesc(UUID alertId);

    Optional<NotificationAttempt> findFirstByChannelIdAndAccountIdAndStatusOrderBySentAtDesc(
        UUID channelId,
        UUID accountId,
        NotificationAttemptStatus status
    );

    Optional<NotificationAttempt> findFirstByChannelIdAndAccountIdAndStatusInOrderByUpdatedAtDesc(
        UUID channelId,
        UUID accountId,
        Collection<NotificationAttemptStatus> statuses
    );

    Optional<NotificationAttempt> findFirstByChannelIdAndAccountIdAndDeliveryEventTypeOrderByCreatedAtDesc(
        UUID channelId,
        UUID accountId,
        NotificationEventType deliveryEventType
    );

    long countByChannelIdAndAccountIdAndStatus(
        UUID channelId,
        UUID accountId,
        NotificationAttemptStatus status
    );

    @Query(
        """
        select min(attempt.createdAt)
        from NotificationAttempt attempt
        where attempt.channelId = :channelId
          and attempt.accountId = :accountId
          and attempt.status in :statuses
        """
    )
    Optional<Instant> findOldestCreatedAtByChannelAndStatus(
        @Param("channelId") UUID channelId,
        @Param("accountId") UUID accountId,
        @Param("statuses") Collection<NotificationAttemptStatus> statuses
    );

    Optional<NotificationAttempt> findByIdempotencyKey(String idempotencyKey);

    boolean existsByAlertIdAndChannelIdAndDeliveryEventTypeAndStatusAndCreatedAtGreaterThanEqual(
        UUID alertId,
        UUID channelId,
        NotificationEventType event,
        NotificationAttemptStatus status,
        Instant channelUpdatedAt
    );

    String RECOVERY_ORDER = """
    and (attempt.deliveryEventType <> ALERT_RECOVERED or not exists (
        select opening.id from NotificationAttempt opening
        where opening.alertId = attempt.alertId and opening.channelId = attempt.channelId
          and opening.deliveryEventType = ALERT_CREATED
          and opening.status in (PENDING, PROCESSING, RETRYING)
    ))
    """;

    @Query(
        """
        select attempt
        from NotificationAttempt attempt
        where ((
                attempt.status in :readyStatuses
                and attempt.nextAttemptAt <= :now
                and (attempt.lockedAt is null or attempt.lockedAt <= :lockExpiredBefore)
              )
           or (
                attempt.status = :processingStatus
                and attempt.lockedAt <= :lockExpiredBefore
              ))
        """ +
            RECOVERY_ORDER +
            """
            order by attempt.createdAt asc
            """
    )
    List<NotificationAttempt> findClaimCandidates(
        @Param("readyStatuses") List<NotificationAttemptStatus> readyStatuses,
        @Param("processingStatus") NotificationAttemptStatus processingStatus,
        @Param("now") Instant now,
        @Param("lockExpiredBefore") Instant lockExpiredBefore,
        Pageable pageable
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        """
        update NotificationAttempt attempt
        set attempt.status = :processingStatus,
            attempt.lockedAt = :lockedAt,
            attempt.lockedBy = :lockedBy,
            attempt.updatedAt = :lockedAt
        where attempt.id = :attemptId
        """ +
            RECOVERY_ORDER +
            """
              and (
                    (
                        attempt.status in :readyStatuses
                        and attempt.nextAttemptAt <= :lockedAt
                        and (attempt.lockedAt is null or attempt.lockedAt <= :lockExpiredBefore)
                    )
                    or (
                        attempt.status = :processingStatus
                        and attempt.lockedAt <= :lockExpiredBefore
                    )
                  )
            """
    )
    int claim(
        @Param("attemptId") UUID attemptId,
        @Param("readyStatuses") List<NotificationAttemptStatus> readyStatuses,
        @Param("processingStatus") NotificationAttemptStatus processingStatus,
        @Param("lockedAt") Instant lockedAt,
        @Param("lockedBy") String lockedBy,
        @Param("lockExpiredBefore") Instant lockExpiredBefore
    );

    long countByStatus(NotificationAttemptStatus status);

    long deleteByCreatedAtBefore(Instant createdAtBefore);
}
