package com.voltcanary.device.service;

import com.voltcanary.common.events.device.MaintenanceStatus;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.domain.MaintenanceOperation;
import com.voltcanary.device.domain.MaintenanceWindow;
import com.voltcanary.device.repository.MaintenanceStatusCriteria;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;

/** Applies owner and membership filters before paging the operation records. */
final class MaintenanceOperationFilters {

    private MaintenanceOperationFilters() {}

    static Specification<MaintenanceOperation> matching(
        UUID accountId,
        Instant from,
        Instant to,
        MaintenanceStatus status,
        boolean includeCancelled,
        List<UUID> deviceIds,
        UUID locationId,
        Instant now
    ) {
        return Specification.allOf(
            MaintenanceStatusCriteria.matching(status, now),
            (root, query, builder) -> {
                List<Predicate> predicates = new ArrayList<>();
                predicates.add(builder.equal(root.get("accountId"), accountId));
                if (!includeCancelled) {
                    predicates.add(builder.isNull(root.get("cancelledAt")));
                }
                if (from != null) {
                    predicates.add(builder.greaterThan(root.get("endAt"), from));
                }
                if (to != null) {
                    predicates.add(builder.lessThan(root.get("startAt"), to));
                }
                if (!deviceIds.isEmpty() || locationId != null) {
                    var membership = query.subquery(UUID.class);
                    var window = membership.from(MaintenanceWindow.class);
                    List<Predicate> members = new ArrayList<>();
                    members.add(builder.equal(window.get("operationId"), root.get("id")));
                    members.add(builder.equal(window.get("accountId"), accountId));
                    if (!deviceIds.isEmpty()) {
                        members.add(window.get("deviceId").in(deviceIds));
                    }
                    if (locationId != null) {
                        var device = membership.from(Device.class);
                        members.add(builder.equal(device.get("id"), window.get("deviceId")));
                        members.add(builder.equal(device.get("accountId"), accountId));
                        members.add(builder.equal(device.get("locationId"), locationId));
                    }
                    membership
                        .select(window.get("operationId"))
                        .where(members.toArray(Predicate[]::new));
                    predicates.add(builder.exists(membership));
                }
                return builder.and(predicates.toArray(Predicate[]::new));
            }
        );
    }
}
