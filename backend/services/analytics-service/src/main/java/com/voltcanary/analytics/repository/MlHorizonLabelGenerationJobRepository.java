package com.voltcanary.analytics.repository;

import com.voltcanary.analytics.domain.MlHorizonLabelGenerationJob;
import com.voltcanary.analytics.domain.MlHorizonLabelGenerationStatus;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MlHorizonLabelGenerationJobRepository
    extends JpaRepository<MlHorizonLabelGenerationJob, UUID>
{
    @Query(
        value = "select * from ml_horizon_label_generation_jobs where id=:id for update skip locked",
        nativeQuery = true
    )
    Optional<MlHorizonLabelGenerationJob> tryLockById(@Param("id") UUID id);

    List<MlHorizonLabelGenerationJob> findByStatusInOrderBySubmittedAtAsc(
        Collection<MlHorizonLabelGenerationStatus> statuses,
        Pageable page
    );

    Optional<MlHorizonLabelGenerationJob> findByIdAndAccountId(UUID id, UUID accountId);
    Optional<MlHorizonLabelGenerationJob> findFirstByAccountIdAndIdempotencyKeyAndStatusInOrderBySubmittedAtDesc(
        UUID accountId,
        String idempotencyKey,
        Collection<MlHorizonLabelGenerationStatus> statuses
    );
}
