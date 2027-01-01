package com.voltcanary.device.repository;

import com.voltcanary.device.domain.Location;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LocationRepository extends JpaRepository<Location, UUID> {
    List<Location> findByAccountIdOrderByCreatedAtAsc(UUID accountId);

    Optional<Location> findByIdAndAccountId(UUID id, UUID accountId);

    @Query(
        "select location.id from Location location " +
            "where location.accountId=:accountId and location.id in :ids"
    )
    Set<UUID> findIdsInAccount(
        @Param("accountId") UUID accountId,
        @Param("ids") Collection<UUID> ids
    );
}
