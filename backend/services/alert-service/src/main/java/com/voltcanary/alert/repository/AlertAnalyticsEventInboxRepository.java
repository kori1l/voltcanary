package com.voltcanary.alert.repository;

import com.voltcanary.alert.domain.AlertAnalyticsEventInboxEntry;
import com.voltcanary.alert.domain.AlertAnalyticsEventInboxStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AlertAnalyticsEventInboxRepository
    extends JpaRepository<AlertAnalyticsEventInboxEntry, UUID>, ManagedRows
{
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select entry from AlertAnalyticsEventInboxEntry entry where entry.id=:id")
    Optional<AlertAnalyticsEventInboxEntry> lockById(@Param("id") UUID id);

    default Optional<AlertAnalyticsEventInboxEntry> lockCurrent(UUID id) {
        Optional<AlertAnalyticsEventInboxEntry> entry = lockById(id);
        entry.ifPresent(this::refresh);
        return entry;
    }

    /** Stores the entry and returns it with the values exactly as the database keeps them. */
    default AlertAnalyticsEventInboxEntry saveAsSnapshot(AlertAnalyticsEventInboxEntry entry) {
        saveAndFlush(entry);
        refresh(entry);
        detach(entry);
        return entry;
    }

    Optional<AlertAnalyticsEventInboxEntry> findBySourceNameAndEventId(
        String sourceName,
        UUID eventId
    );

    @Query(
        """
        select entry
        from AlertAnalyticsEventInboxEntry entry
        where (entry.status in :retryableStatuses and entry.nextAttemptAt <= :now)
           or (entry.status = :processingStatus and entry.processingStartedAt <= :staleBefore)
        order by entry.updatedAt
        """
    )
    List<AlertAnalyticsEventInboxEntry> findDue(
        @Param("retryableStatuses") Collection<AlertAnalyticsEventInboxStatus> retryableStatuses,
        @Param("processingStatus") AlertAnalyticsEventInboxStatus processingStatus,
        @Param("now") Instant now,
        @Param("staleBefore") Instant staleBefore,
        Pageable pageable
    );
}
