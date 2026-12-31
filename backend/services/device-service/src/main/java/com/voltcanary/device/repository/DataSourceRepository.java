package com.voltcanary.device.repository;

import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.events.device.DataSourceProtocol;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.device.domain.DataSource;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DataSourceRepository extends JpaRepository<DataSource, UUID> {
    interface ConnectionCandidate {
        UUID getDeviceId();
        String getDeviceName();
        UUID getDataSourceId();
        String getAdapterConfig();
    }

    @org.springframework.data.jpa.repository.Query(
        """
        select device.id as deviceId, device.name as deviceName, source.id as dataSourceId,
               source.adapterConfigJson as adapterConfig
        from DataSource source join Device device on device.id = source.deviceId
        where device.accountId = :accountId and device.deletedAt is null
          and device.status <> :excludedStatus
          and source.protocol = :protocol and source.adapterConfigJson is not null
        order by device.id, source.id
        """
    )
    List<ConnectionCandidate> connectionCandidates(
        UUID accountId,
        DataSourceProtocol protocol,
        DeviceStatus excludedStatus
    );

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

    interface SourceName {
        UUID getDeviceId();
        String getSourceId();
    }

    @org.springframework.data.jpa.repository.Query(
        """
        select source.deviceId as deviceId, source.sourceId as sourceId
        from DataSource source where source.deviceId in :deviceIds
        """
    )
    List<SourceName> findNamesByDeviceIds(
        @org.springframework.data.repository.query.Param("deviceIds") Collection<UUID> deviceIds
    );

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

    @org.springframework.data.jpa.repository.Query(
        """
        select count(source) > 0
        from DataSource source
        join Device device on device.id = source.deviceId
        join Account account on account.id = device.accountId
        where device.id = :deviceId and source.sourceId = :sourceId and source.enabled = true
          and source.status = :sourceStatus and device.status = :deviceStatus
          and account.status = :accountStatus
        """
    )
    boolean existsReporting(
        UUID deviceId,
        String sourceId,
        SourceStatus sourceStatus,
        DeviceStatus deviceStatus,
        AccountStatus accountStatus
    );

    Optional<DataSource> findByTokenPrefix(String tokenPrefix);

    Optional<DataSource> findFirstBySourceId(String sourceId);
}
