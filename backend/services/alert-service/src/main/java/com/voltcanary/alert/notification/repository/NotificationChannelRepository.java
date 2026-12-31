package com.voltcanary.alert.notification.repository;

import com.voltcanary.alert.notification.domain.NotificationChannel;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface NotificationChannelRepository extends JpaRepository<NotificationChannel, UUID> {
    List<NotificationChannel> findByAccountIdOrderByCreatedAtDesc(UUID accountId);

    List<NotificationChannel> findByAccountIdAndEnabledTrueOrderByCreatedAtDesc(UUID accountId);

    Optional<NotificationChannel> findByIdAndAccountId(UUID id, UUID accountId);

    List<NotificationChannel> findByAccountIdAndIdIn(UUID accountId, List<UUID> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
        "select c from NotificationChannel c where c.accountId = ?1 and c.id in ?2 order by c.id"
    )
    List<NotificationChannel> lockSelected(UUID accountId, List<UUID> ids);
}
