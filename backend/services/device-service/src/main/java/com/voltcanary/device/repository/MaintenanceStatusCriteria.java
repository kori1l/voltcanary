package com.voltcanary.device.repository;

import com.voltcanary.common.events.device.MaintenanceStatus;
import java.time.Instant;
import org.springframework.data.jpa.domain.Specification;

public final class MaintenanceStatusCriteria {

    private MaintenanceStatusCriteria() {}

    public static <T> Specification<T> matching(MaintenanceStatus status, Instant now) {
        if (status == null) {
            return Specification.unrestricted();
        }
        return (root, query, cb) ->
            switch (status) {
                case CANCELLED -> cb.isNotNull(root.get("cancelledAt"));
                case SCHEDULED -> cb.and(
                    cb.isNull(root.get("cancelledAt")),
                    cb.greaterThan(root.get("startAt"), now)
                );
                case ACTIVE -> cb.and(
                    cb.isNull(root.get("cancelledAt")),
                    cb.lessThanOrEqualTo(root.get("startAt"), now),
                    cb.greaterThan(root.get("endAt"), now)
                );
                case FINISHED -> cb.and(
                    cb.isNull(root.get("cancelledAt")),
                    cb.lessThanOrEqualTo(root.get("endAt"), now)
                );
            };
    }
}
