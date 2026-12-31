package com.voltcanary.alert.repository;

import com.voltcanary.alert.domain.AlertEvent;
import com.voltcanary.alert.domain.AlertEventType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AlertEventRepository extends JpaRepository<AlertEvent, UUID> {
    List<AlertEvent> findByAlertIdOrderByCreatedAtDesc(UUID alertId);

    @Query(
        """
        select event.alertId from AlertEvent event
        where event.alertId in :alertIds and event.eventType = :eventType
        """
    )
    Set<UUID> findAlertIdsWithEvent(
        @Param("alertIds") Collection<UUID> alertIds,
        @Param("eventType") AlertEventType eventType
    );

    long deleteByCreatedAtBefore(Instant createdAtBefore);
}
