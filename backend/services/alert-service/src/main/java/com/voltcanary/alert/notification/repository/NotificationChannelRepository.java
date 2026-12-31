package com.voltcanary.alert.notification.repository;

import com.voltcanary.alert.notification.domain.NotificationChannel;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationChannelRepository extends JpaRepository<NotificationChannel, UUID> {
    List<NotificationChannel> findByAccountIdOrderByCreatedAtDesc(UUID accountId);

    List<NotificationChannel> findByAccountIdAndEnabledTrueOrderByCreatedAtDesc(UUID accountId);

    Optional<NotificationChannel> findByIdAndAccountId(UUID id, UUID accountId);

    List<NotificationChannel> findByAccountIdAndIdIn(UUID accountId, List<UUID> ids);

    @org.springframework.data.jpa.repository.Lock(
        jakarta.persistence.LockModeType.PESSIMISTIC_WRITE
    )
    @org.springframework.data.jpa.repository.Query(
        "select c from NotificationChannel c where c.accountId = ?1 and c.id in ?2 order by c.id"
    )
    List<NotificationChannel> lockSelected(UUID accountId, List<UUID> ids);
}
