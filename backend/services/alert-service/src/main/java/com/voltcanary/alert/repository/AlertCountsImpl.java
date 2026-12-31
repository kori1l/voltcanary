package com.voltcanary.alert.repository;

import com.voltcanary.alert.domain.Alert;
import jakarta.persistence.EntityManager;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;

@RequiredArgsConstructor
class AlertCountsImpl implements AlertCounts {

    private final EntityManager entityManager;

    @Override
    public Map<String, Long> countBy(String field, Specification<Alert> filter) {
        var cb = entityManager.getCriteriaBuilder();
        var query = cb.createQuery(Object[].class);
        var root = query.from(Alert.class);
        query
            .multiselect(root.get(field), cb.count(root))
            .where(filter.toPredicate(root, query, cb))
            .groupBy(root.get(field));
        Map<String, Long> result = new LinkedHashMap<>();
        for (var row : entityManager.createQuery(query).getResultList()) {
            result.put(row[0].toString(), ((Number) row[1]).longValue());
        }
        return result;
    }
}
