package com.voltcanary.analytics.repository;

import com.voltcanary.analytics.domain.MaintenanceWindowReadModel;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MaintenanceWindowReadModelRepository
    extends JpaRepository<MaintenanceWindowReadModel, UUID>
{
    @Query(
        """
        select window
        from MaintenanceWindowReadModel window
        where window.deviceId = :deviceId
          and window.cancelledAt is null
          and window.startAt < :to
          and window.endAt > :from
        order by window.startAt asc
        """
    )
    List<MaintenanceWindowReadModel> findActiveOverlapping(
        @Param("deviceId") UUID deviceId,
        @Param("from") Instant from,
        @Param("to") Instant to
    );

    @Query(
        """
        select window
        from MaintenanceWindowReadModel window
        where window.deviceId in :deviceIds
          and window.cancelledAt is null
          and window.startAt < :to
          and window.endAt > :from
        order by window.startAt asc
        """
    )
    List<MaintenanceWindowReadModel> findActiveOverlappingDevices(
        @Param("deviceIds") Collection<UUID> deviceIds,
        @Param("from") Instant from,
        @Param("to") Instant to
    );
}
