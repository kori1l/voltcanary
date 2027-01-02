package com.voltcanary.alert.repository;

import com.voltcanary.alert.domain.Alert;
import com.voltcanary.alert.domain.AlertEventType;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.alert.AlertStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AlertRepository
    extends JpaRepository<Alert, UUID>, JpaSpecificationExecutor<Alert>, AlertCounts, ManagedRows
{
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select alert from Alert alert where alert.id=:id")
    Optional<Alert> lockById(@Param("id") UUID id);

    default Optional<Alert> lockCurrent(UUID id) {
        Optional<Alert> alert = lockById(id);
        alert.ifPresent(this::refresh);
        return alert;
    }

    List<Alert> findTop100ByOrderByCreatedAtDesc();

    Optional<Alert> findFirstByDeduplicationKeyOrderByCreatedAtDesc(String deduplicationKey);

    Optional<Alert> findFirstBySourceEventId(UUID sourceEventId);

    Optional<Alert> findFirstByDeduplicationKeyStartingWithAndStatusNotAndCreatedAtBetweenOrderByCreatedAtDesc(
        String prefix,
        AlertStatus status,
        Instant from,
        Instant to
    );

    /** Locks the oldest alerts that have no event of the given type yet, one page at a time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
        """
        select alert
        from Alert alert
        where alert.status = :status
          and alert.severity = :severity
          and alert.createdAt < :createdBefore
          and not exists (
            select event.id from AlertEvent event
            where event.alertId = alert.id and event.eventType = :missingEvent
          )
        order by alert.createdAt asc, alert.id asc
        """
    )
    List<Alert> lockOldestWithoutEvent(
        @Param("status") AlertStatus status,
        @Param("severity") AlertSeverity severity,
        @Param("createdBefore") Instant createdBefore,
        @Param("missingEvent") AlertEventType missingEvent,
        Limit limit
    );

    Optional<Alert> findFirstByDeviceIdAndAlertTypeAndSeverityAndStatusNotAndCreatedAtBetweenOrderByCreatedAtDesc(
        UUID deviceId,
        String alertType,
        AlertSeverity severity,
        AlertStatus status,
        Instant createdAtFrom,
        Instant createdAtTo
    );

    @Query(
        """
        select alert
        from Alert alert
        where alert.deviceId = :deviceId
          and alert.status <> :resolvedStatus
          and (
            (alert.calculationWindowStart is not null
              and alert.calculationWindowEnd is not null
              and alert.calculationWindowStart < :to
              and alert.calculationWindowEnd > :from)
            or (alert.calculationWindowStart is null
              and alert.calculationWindowEnd is null
              and alert.createdAt >= :from
              and alert.createdAt < :to)
          )
          and not exists (
            select suppression.id from AlertSuppression suppression
            where suppression.alertId = alert.id
              and suppression.maintenanceWindowId = :maintenanceWindowId
          )
        order by alert.createdAt asc
        """
    )
    List<Alert> findSuppressibleOverlapping(
        @Param("deviceId") UUID deviceId,
        @Param("maintenanceWindowId") UUID maintenanceWindowId,
        @Param("from") Instant from,
        @Param("to") Instant to,
        @Param("resolvedStatus") AlertStatus resolvedStatus
    );

    long deleteByStatusAndResolvedAtBefore(AlertStatus status, Instant resolvedAtBefore);
}
