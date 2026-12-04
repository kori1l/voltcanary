package com.voltcanary.device.repository;

import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.device.domain.DataSource;
import com.voltcanary.device.domain.DataSourceProtocol;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DataSourceRepository extends JpaRepository<DataSource, UUID> {
    @org.springframework.data.jpa.repository.Lock(
        jakarta.persistence.LockModeType.PESSIMISTIC_WRITE
    )
    Optional<DataSource> findByIdAndDeviceId(UUID id, UUID deviceId);

    @org.springframework.data.jpa.repository.Lock(
        jakarta.persistence.LockModeType.PESSIMISTIC_WRITE
    )
    @org.springframework.data.jpa.repository.Query(
        "select source from DataSource source where source.id=:id"
    )
    Optional<DataSource> lockById(@org.springframework.data.repository.query.Param("id") UUID id);

    List<DataSource> findByDeviceId(UUID deviceId);

    List<DataSource> findByDeviceIdIn(List<UUID> deviceIds);

    @org.springframework.data.jpa.repository.Lock(
        jakarta.persistence.LockModeType.PESSIMISTIC_WRITE
    )
    @org.springframework.data.jpa.repository.Query(
        "select source from DataSource source where source.deviceId in :deviceIds order by source.id"
    )
    List<DataSource> lockForRuntimeByDeviceIds(
        @org.springframework.data.repository.query.Param("deviceIds") List<UUID> deviceIds
    );

    long countByProtocol(DataSourceProtocol protocol);

    long countByStatus(SourceStatus status);

    Optional<DataSource> findByTokenPrefix(String tokenPrefix);

    Optional<DataSource> findFirstBySourceId(String sourceId);
}
