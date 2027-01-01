package com.voltcanary.alert.repository;

import com.voltcanary.alert.domain.AlertRule;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AlertRuleRepository
    extends JpaRepository<AlertRule, UUID>, JpaSpecificationExecutor<AlertRule>, ManagedRows
{
    List<AlertRule> findByAccountIdOrderByUpdatedAtDesc(UUID accountId);

    Optional<AlertRule> findByIdAndAccountId(UUID id, UUID accountId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select rule from AlertRule rule where rule.id=:id and rule.accountId=:accountId")
    Optional<AlertRule> lockOwned(@Param("id") UUID id, @Param("accountId") UUID accountId);

    default Optional<AlertRule> lockCurrentOwned(UUID id, UUID accountId) {
        Optional<AlertRule> rule = lockOwned(id, accountId);
        rule.ifPresent(this::refresh);
        return rule;
    }
}
