package com.voltcanary.device.repository;

import com.voltcanary.device.domain.Account;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountRepository extends JpaRepository<Account, UUID>, AccountReloading {
    Optional<Account> findByUserId(UUID userId);

    List<Account> findByUserIdIn(List<UUID> userIds);

    Optional<Account> findByOrganizationWorkspaceId(UUID organizationWorkspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select account from Account account where account.userId=:userId")
    Optional<Account> lockByUserId(@Param("userId") UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select account from Account account where account.id=:id")
    Optional<Account> lockById(@Param("id") UUID id);
}
