package com.voltcanary.device.repository;

import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.device.domain.Account;
import com.voltcanary.device.domain.Device;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DeviceRepository extends JpaRepository<Device, UUID> {
    @org.springframework.data.jpa.repository.Modifying
    @Query(
        value = "update usage_device set temporary_demo=false where device_id=:id and temporary_demo",
        nativeQuery = true
    )
    void preserveHistory(@Param("id") UUID id);

    List<Device> findByAccountIdOrderByCreatedAtAsc(UUID accountId);

    @org.springframework.data.jpa.repository.Lock(
        jakarta.persistence.LockModeType.PESSIMISTIC_WRITE
    )
    @Query("select device from Device device where device.accountId=:accountId order by device.id")
    List<Device> lockForLifecycleByAccount(@Param("accountId") UUID accountId);

    Optional<Device> findByIdAndAccountId(UUID id, UUID accountId);

    interface TypedDevice {
        UUID getId();
        String getTypeCode();
    }

    /** Devices of the active account of the user; the others are left out. */
    @Query(
        """
        select device.id as id, type.code as typeCode
        from Device device, Account account, DeviceType type
        where device.id in :ids
          and device.accountId = account.id
          and type.id = device.deviceTypeId
          and account.userId = :userId
          and account.status = com.voltcanary.common.events.identity.AccountStatus.ACTIVE
        """
    )
    List<TypedDevice> findOwnedByUser(
        @Param("ids") Collection<UUID> ids,
        @Param("userId") UUID userId
    );

    @Query(
        "select device.id from Device device where device.accountId=:accountId and device.id in :ids"
    )
    Set<UUID> findIdsInAccount(
        @Param("accountId") UUID accountId,
        @Param("ids") Collection<UUID> ids
    );

    @org.springframework.data.jpa.repository.Lock(
        jakarta.persistence.LockModeType.PESSIMISTIC_WRITE
    )
    @Query("select device from Device device where device.id=:id and device.accountId=:accountId")
    Optional<Device> lockOwned(@Param("id") UUID id, @Param("accountId") UUID accountId);

    long countByStatus(DeviceStatus status);

    long countByDeviceTypeId(UUID deviceTypeId);

    @Query(
        value = """
        select count(*) from source_variable_bindings binding
        join data_sources source on source.id=binding.data_source_id
        where source.device_id=:deviceId and binding.enabled=true
        """,
        nativeQuery = true
    )
    long countEnabledVariableBindings(@Param("deviceId") UUID deviceId);

    @Query(
        """
        select count(device) > 0
        from Device device, Account account
        where device.id = :id
          and device.accountId = account.id
          and account.userId = :userId
          and account.status = com.voltcanary.common.events.identity.AccountStatus.ACTIVE
        """
    )
    boolean existsByIdAndAccountUserId(@Param("id") UUID id, @Param("userId") UUID userId);
}
