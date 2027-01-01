package com.voltcanary.alert.repository;

import com.voltcanary.alert.domain.AlertSuppression;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AlertSuppressionRepository extends JpaRepository<AlertSuppression, UUID> {
    boolean existsBySourceEventId(UUID sourceEventId);

    boolean existsByAlertIdAndMaintenanceWindowId(UUID alertId, UUID maintenanceWindowId);

    @Query(
        """
        select suppression.sourceEventId from AlertSuppression suppression
        where suppression.sourceEventId in :sourceEventIds
        """
    )
    Set<UUID> findRecordedSourceEvents(@Param("sourceEventIds") Collection<UUID> sourceEventIds);
}
