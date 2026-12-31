package com.voltcanary.alert.repository;

import com.voltcanary.alert.domain.AlertRule;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface AlertRuleRepository
    extends JpaRepository<AlertRule, UUID>, JpaSpecificationExecutor<AlertRule>, ManagedRows
{
    List<AlertRule> findByAccountIdOrderByUpdatedAtDesc(UUID accountId);

    Optional<AlertRule> findByIdAndAccountId(UUID id, UUID accountId);

    @org.springframework.data.jpa.repository.Lock(
        jakarta.persistence.LockModeType.PESSIMISTIC_WRITE
    )
    @org.springframework.data.jpa.repository.Query(
        "select rule from AlertRule rule where rule.id=:id and rule.accountId=:accountId"
    )
    Optional<AlertRule> lockOwned(
        @org.springframework.data.repository.query.Param("id") UUID id,
        @org.springframework.data.repository.query.Param("accountId") UUID accountId
    );

    default Optional<AlertRule> lockCurrentOwned(UUID id, UUID accountId) {
        Optional<AlertRule> rule = lockOwned(id, accountId);
        rule.ifPresent(this::refresh);
        return rule;
    }
}
