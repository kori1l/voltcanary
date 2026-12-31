package com.voltcanary.device.repository;

import com.voltcanary.device.domain.Account;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountRepository extends JpaRepository<Account, UUID>, AccountReloading {
    Optional<Account> findByUserId(UUID userId);

    List<Account> findByUserIdIn(List<UUID> userIds);

    Optional<Account> findByOrganizationWorkspaceId(UUID organizationWorkspaceId);

    @org.springframework.data.jpa.repository.Lock(
        jakarta.persistence.LockModeType.PESSIMISTIC_WRITE
    )
    @org.springframework.data.jpa.repository.Query(
        "select account from Account account where account.userId=:userId"
    )
    Optional<Account> lockByUserId(
        @org.springframework.data.repository.query.Param("userId") UUID userId
    );

    @org.springframework.data.jpa.repository.Lock(
        jakarta.persistence.LockModeType.PESSIMISTIC_WRITE
    )
    @org.springframework.data.jpa.repository.Query(
        "select account from Account account where account.id=:id"
    )
    Optional<Account> lockById(@org.springframework.data.repository.query.Param("id") UUID id);
}
