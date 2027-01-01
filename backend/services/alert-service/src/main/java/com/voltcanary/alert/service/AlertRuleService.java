package com.voltcanary.alert.service;

import com.voltcanary.alert.domain.AlertFailure;
import com.voltcanary.alert.domain.AlertRule;
import com.voltcanary.alert.domain.AlertRulePolicy;
import com.voltcanary.alert.dto.AlertRuleResponse;
import com.voltcanary.alert.dto.CreateAlertRuleRequest;
import com.voltcanary.alert.dto.UpdateAlertRuleRequest;
import com.voltcanary.alert.repository.AlertRuleRepository;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AlertRuleService {

    private final AlertRuleRepository repository;
    private final AlertRuleWrites writes;
    private final OwnedAlertRules owned;
    private final AlertRuleDefinition definition;
    private final AlertRuleChecks checks;
    private final AlertRuleViews views;
    private final Clock clock;

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public AlertRuleResponse create(
        String userId,
        String accountId,
        CreateAlertRuleRequest request
    ) {
        return create(userId, accountId, request, null);
    }

    /** The key fixes the rule ID, so a repeated request returns the rule it already created. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public AlertRuleResponse create(
        String userId,
        String accountId,
        CreateAlertRuleRequest request,
        String key
    ) {
        UUID scope = owned.account(userId);
        UUID id = key == null ? UUID.randomUUID() : requestedId(parseUuid(userId), scope, key);
        var created = repository.findByIdAndAccountId(id, scope);
        if (created.isPresent()) {
            return replayed(created.get(), request);
        }
        Instant now = clock.instant();
        AlertRule rule = new AlertRule();
        rule.setId(id);
        rule.setAccountId(scope);
        rule.setVersion(AlertRulePolicy.INITIAL_VERSION);
        rule.setCreatedBy(parseUuid(userId));
        rule.setUpdatedBy(parseUuid(userId));
        rule.setCreatedAt(now);
        rule.setUpdatedAt(now);
        definition.applyCreate(rule, request);
        checks.verify(rule, userId, null);
        return views.toResponse(writes.create(rule));
    }

    private static UUID requestedId(UUID user, UUID account, String key) {
        if (key.isBlank() || key.length() > AlertRulePolicy.MAX_REQUEST_KEY_CHARACTERS) {
            throw new ApplicationFailure(
                AlertFailure.IDEMPOTENCY_KEY_INVALID,
                "Idempotency-Key is invalid"
            );
        }
        String identity = String.join(":", "alert-rule", user.toString(), account.toString(), key);
        return UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8));
    }

    private AlertRuleResponse replayed(AlertRule rule, CreateAlertRuleRequest request) {
        if (
            request == null ||
            !Objects.equals(rule.getScopeId(), request.scopeId()) ||
            !rule.getMetric().equals(definition.normalizeMetric(request.metric())) ||
            rule.getRuleType() != request.ruleType()
        ) {
            throw new ApplicationFailure(
                AlertFailure.IDEMPOTENCY_KEY_REUSED,
                "Idempotency key payload conflict"
            );
        }
        return views.toResponse(rule);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public AlertRuleResponse update(
        UUID id,
        String userId,
        String accountId,
        UpdateAlertRuleRequest request
    ) {
        AlertRule rule = draft(owned.required(id, userId));
        int expectedVersion = rule.getVersion();
        checks.requireExpectedVersion(rule, request);
        definition.applyUpdate(rule, request);
        checks.verify(rule, userId, checks.usesVariable(rule) ? rule.getVersion() : null);
        rule.setVersion(rule.getVersion() + 1);
        rule.setUpdatedBy(parseUuid(userId));
        rule.setUpdatedAt(clock.instant());
        return views.toResponse(writes.update(rule, expectedVersion));
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public AlertRuleResponse setEnabled(UUID id, String userId, String accountId, boolean enabled) {
        AlertRule rule = draft(owned.required(id, userId));
        int expectedVersion = rule.getVersion();
        rule.setEnabled(enabled);
        checks.verify(rule, userId, null);
        rule.setVersion(rule.getVersion() + 1);
        rule.setUpdatedBy(parseUuid(userId));
        rule.setUpdatedAt(clock.instant());
        return views.toResponse(writes.update(rule, expectedVersion));
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void delete(UUID id, String userId, String accountId) {
        writes.delete(owned.required(id, userId), parseUuid(userId));
    }

    private AlertRule draft(AlertRule source) {
        var copy = new AlertRule();
        copy.setId(source.getId());
        copy.setAccountId(source.getAccountId());
        copy.setName(source.getName());
        copy.setDescription(source.getDescription());
        copy.setRuleType(source.getRuleType());
        copy.setEnabled(source.isEnabled());
        copy.setScopeType(source.getScopeType());
        copy.setScopeId(source.getScopeId());
        copy.setDeviceType(source.getDeviceType());
        copy.setMetric(source.getMetric());
        copy.setConditionType(source.getConditionType());
        copy.setThreshold(source.getThreshold());
        copy.setThresholdUnit(source.getThresholdUnit());
        copy.setBaselineMultiplier(source.getBaselineMultiplier());
        copy.setMinPoints(source.getMinPoints());
        copy.setSeverity(source.getSeverity());
        copy.setCooldownSeconds(source.getCooldownSeconds());
        copy.setDeduplicationWindowSeconds(source.getDeduplicationWindowSeconds());
        copy.setNotificationChannelIdsJson(source.getNotificationChannelIdsJson());
        copy.setConfigJson(source.getConfigJson());
        copy.setVersion(source.getVersion());
        copy.setCreatedBy(source.getCreatedBy());
        copy.setUpdatedBy(source.getUpdatedBy());
        copy.setCreatedAt(source.getCreatedAt());
        copy.setUpdatedAt(source.getUpdatedAt());
        return copy;
    }

    private UUID parseUuid(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
