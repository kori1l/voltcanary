package com.voltcanary.alert.service;

import com.voltcanary.alert.access.AlertAccessService;
import com.voltcanary.alert.domain.AlertFailure;
import com.voltcanary.alert.domain.AlertRule;
import com.voltcanary.alert.domain.AlertRulePolicy;
import com.voltcanary.alert.domain.AlertRuleScopeFilter;
import com.voltcanary.alert.domain.AlertRuleTypeFilter;
import com.voltcanary.alert.dto.AlertRuleResponse;
import com.voltcanary.alert.dto.AlertRuleSnapshotResponse;
import com.voltcanary.alert.repository.AlertRuleRepository;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Reads the rules of an account and the rules that apply to a device. */
@Service
@RequiredArgsConstructor
public class AlertRuleQueries {

    private final AlertRuleRepository repository;
    private final OwnedAlertRules owned;
    private final AlertRuleDefinition definition;
    private final AlertRuleViews views;
    private final AlertAccessService accessService;

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<AlertRuleResponse> list(
        String userId,
        String accountId,
        Boolean enabled,
        AlertRuleTypeFilter ruleType,
        AlertRuleScopeFilter scopeType,
        String metric,
        int page,
        int size
    ) {
        if (
            page < AlertRulePolicy.FIRST_PAGE ||
            size < AlertRulePolicy.MIN_PAGE_SIZE ||
            size > AlertRulePolicy.MAX_PAGE_SIZE
        ) {
            throw new ApplicationFailure(
                AlertFailure.ALERT_RULE_PAGE_INVALID,
                "page must be non-negative and size must be between 1 and 100"
            );
        }
        UUID scope = owned.account(userId);
        Specification<AlertRule> spec = Specification.allOf(
            equalsIfPresent("accountId", scope),
            equalsIfPresent("enabled", enabled),
            equalsIfPresent("ruleType", ruleType == null ? null : ruleType.selected()),
            equalsIfPresent("scopeType", scopeType == null ? null : scopeType.selected()),
            equalsIfPresent("metric", definition.normalizeMetric(metric))
        );
        var found = repository.findAll(
            spec,
            PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "updatedAt", "id"))
        );
        return found.stream().map(views::toResponse).toList();
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public AlertRuleResponse get(UUID id, String userId, String accountId) {
        return views.toResponse(owned.required(id, userId));
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<AlertRuleResponse> effectiveForDevice(
        String userId,
        String accountId,
        UUID deviceId,
        String correlationId
    ) {
        UUID scope = owned.account(userId);
        if (deviceId == null) {
            throw new ApplicationFailure(AlertFailure.RULE_DEVICE_MISSING, "deviceId is required");
        }
        AlertAccessService.DeviceRuleContext device = accessService.resolveDeviceRuleContext(
            deviceId,
            correlationId
        );
        if (device != null && device.accountId() != null && !scope.equals(device.accountId())) {
            throw new ApplicationFailure(AlertFailure.DEVICE_NOT_FOUND, "Device not found");
        }
        Specification<AlertRule> spec = Specification.allOf(
            equalsIfPresent("accountId", scope),
            equalsIfPresent("enabled", true)
        );
        return repository
            .findAll(spec, Sort.by(Sort.Direction.DESC, "updatedAt"))
            .stream()
            .filter(rule -> appliesToDevice(rule, deviceId, device))
            .map(views::toResponse)
            .toList();
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<AlertRuleSnapshotResponse> effectiveRuleSnapshotsForDevice(
        UUID deviceId,
        String correlationId
    ) {
        if (deviceId == null) {
            throw new ApplicationFailure(AlertFailure.RULE_DEVICE_MISSING, "deviceId is required");
        }
        AlertAccessService.DeviceRuleContext device = accessService.resolveDeviceRuleContext(
            deviceId,
            correlationId
        );
        if (device == null || device.accountId() == null) {
            throw new ApplicationFailure(AlertFailure.DEVICE_NOT_FOUND, "Device not found");
        }
        Specification<AlertRule> spec = Specification.allOf(
            equalsIfPresent("accountId", device.accountId()),
            equalsIfPresent("enabled", true)
        );
        return repository
            .findAll(spec, Sort.by(Sort.Direction.DESC, "updatedAt"))
            .stream()
            .filter(rule -> appliesToDevice(rule, deviceId, device))
            .map(views::toSnapshot)
            .toList();
    }

    private boolean appliesToDevice(
        AlertRule rule,
        UUID deviceId,
        AlertAccessService.DeviceRuleContext device
    ) {
        return switch (rule.getScopeType()) {
            case FLEET -> true;
            case DEVICE -> deviceId.equals(rule.getScopeId());
            case LOCATION -> device != null &&
                device.locationId() != null &&
                device.locationId().equals(rule.getScopeId());
            case DEVICE_TYPE -> device != null &&
                device.type() != null &&
                device.type().equalsIgnoreCase(rule.getDeviceType());
        };
    }

    private <T> Specification<AlertRule> equalsIfPresent(String field, T value) {
        return value == null
            ? Specification.unrestricted()
            : (root, query, criteriaBuilder) -> criteriaBuilder.equal(root.get(field), value);
    }
}
