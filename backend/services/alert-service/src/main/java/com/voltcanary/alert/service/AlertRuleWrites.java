package com.voltcanary.alert.service;

import com.voltcanary.alert.domain.AlertFailure;
import com.voltcanary.alert.domain.AlertRule;
import com.voltcanary.alert.notification.application.RuleDestinations;
import com.voltcanary.alert.repository.AlertRuleRepository;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.web.OrganizationAudit;
import com.voltcanary.common.web.OrganizationAudit.Action;
import com.voltcanary.common.web.OrganizationAudit.Snapshot;
import com.voltcanary.common.web.OrganizationSelection;
import java.sql.SQLException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Only local persistence follows remote validation; the locked version must still match. */
@Service
@RequiredArgsConstructor
public class AlertRuleWrites {

    private static final String UNIQUE_VIOLATION_SQL_STATE = "23505";

    private final AlertRuleRepository repository;
    private final OrganizationAudit audit;
    private final RuleDestinations destinations;

    private Snapshot snapshot(AlertRule rule) {
        return new Snapshot(rule.getScopeId(), rule.isEnabled(), rule.getThreshold(), null, null);
    }

    @Transactional
    public AlertRule create(AlertRule validated) {
        destinations.validate(validated, true);
        var created = persist(validated);
        audit.record(
            OrganizationSelection.current(),
            created.getAccountId(),
            created.getCreatedBy(),
            created.getId(),
            Action.RULE_CREATED,
            null,
            snapshot(created)
        );
        return created;
    }

    @Transactional
    public AlertRule update(AlertRule validated, int expectedVersion) {
        var actual = requireVersion(validated.getId(), validated.getAccountId(), expectedVersion);
        destinations.validate(validated, true);
        audit.record(
            OrganizationSelection.current(),
            validated.getAccountId(),
            validated.getUpdatedBy(),
            validated.getId(),
            Action.RULE_UPDATED,
            snapshot(actual),
            snapshot(validated)
        );
        return persist(validated);
    }

    private AlertRule persist(AlertRule rule) {
        try {
            return repository.saveAndFlush(rule);
        } catch (DataIntegrityViolationException failure) {
            if (
                failure.getMostSpecificCause() instanceof SQLException sql &&
                UNIQUE_VIOLATION_SQL_STATE.equals(sql.getSQLState())
            ) {
                throw new ApplicationFailure(
                    AlertFailure.ALERT_RULE_DUPLICATE,
                    "Alert rule already exists",
                    failure
                );
            }
            throw failure;
        }
    }

    @Transactional
    public void delete(AlertRule validated, UUID actor) {
        var actual = requireVersion(
            validated.getId(),
            validated.getAccountId(),
            validated.getVersion()
        );
        audit.record(
            OrganizationSelection.current(),
            actual.getAccountId(),
            actor,
            actual.getId(),
            Action.RULE_DELETED,
            snapshot(actual),
            null
        );
        repository.delete(actual);
    }

    private AlertRule requireVersion(UUID id, UUID account, int version) {
        var actual = repository
            .lockCurrentOwned(id, account)
            .orElseThrow(() ->
                new ApplicationFailure(AlertFailure.ALERT_RULE_NOT_FOUND, "Alert rule not found")
            );
        if (actual.getVersion() != version) {
            throw new ApplicationFailure(
                AlertFailure.ALERT_RULE_CHANGED,
                "Alert rule changed; reload"
            );
        }
        return actual;
    }
}
