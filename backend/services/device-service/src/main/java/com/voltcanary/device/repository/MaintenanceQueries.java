package com.voltcanary.device.repository;

import com.voltcanary.common.events.device.MaintenanceStatus;
import com.voltcanary.device.domain.MaintenanceOperation;
import com.voltcanary.device.domain.MaintenanceWindow;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MaintenanceQueries {

    private final EntityManager entityManager;
    private final Clock clock;

    public List<MaintenanceOperation> operations(
        Specification<MaintenanceOperation> spec,
        int offset,
        int limit
    ) {
        return page(MaintenanceOperation.class, spec, offset, limit, true);
    }

    public List<MaintenanceWindow> windows(
        Specification<MaintenanceWindow> spec,
        MaintenanceStatus status,
        int offset,
        int limit
    ) {
        Instant now = clock.instant();
        Specification<MaintenanceWindow> state = MaintenanceStatusCriteria.matching(status, now);
        return page(MaintenanceWindow.class, spec.and(state), offset, limit, false);
    }

    private <T> List<T> page(
        Class<T> type,
        Specification<T> spec,
        int offset,
        int limit,
        boolean ascending
    ) {
        var cb = entityManager.getCriteriaBuilder();
        var query = cb.createQuery(type);
        var root = query.from(type);
        query
            .select(root)
            .where(spec.toPredicate(root, query, cb))
            .orderBy(
                ascending ? cb.asc(root.get("startAt")) : cb.desc(root.get("startAt")),
                cb.asc(root.get("id"))
            );
        return entityManager
            .createQuery(query)
            .setFirstResult(offset)
            .setMaxResults(limit)
            .getResultList();
    }
}
