package com.voltcanary.alert.service;

import com.voltcanary.alert.access.AlertAccessService;
import com.voltcanary.alert.domain.AlertFailure;
import com.voltcanary.alert.domain.AlertRule;
import com.voltcanary.alert.dto.UpdateAlertRuleRequest;
import com.voltcanary.alert.notification.application.RuleDestinations;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.web.OrganizationSelection;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** What a rule refers to must exist and belong to its account before the rule is stored. */
@Component
@RequiredArgsConstructor
class AlertRuleChecks {

    private final AlertAccessService access;
    private final RuleDestinations destinations;
    private final VariableRuleValidation variableRules;

    boolean usesVariable(AlertRule rule) {
        return variableRules.applies(rule.getMetric(), variableRules.config(rule));
    }

    void verify(AlertRule rule, String userId, Integer expectedVersion) {
        if (OrganizationSelection.current() != null) {
            access.requireRuleResource(rule);
        }
        destinations.validate(rule, false);
        variableRules.validate(rule, userId, expectedVersion);
    }

    /** A named version must be current. An editor of a variable rule must always name one. */
    void requireExpectedVersion(AlertRule rule, UpdateAlertRuleRequest request) {
        if (
            request != null &&
            request.expectedVersion() != null &&
            request.expectedVersion() != rule.getVersion()
        ) {
            throw new ApplicationFailure(
                AlertFailure.ALERT_RULE_CHANGED,
                "Alert rule changed; reload"
            );
        }
        if (!usesVariable(rule)) {
            return;
        }
        Object expected =
            request == null || request.config() == null
                ? null
                : request.config().get("expectedVersion");
        if (!(expected instanceof Number number) || number.intValue() != rule.getVersion()) {
            throw new ApplicationFailure(
                AlertFailure.ALERT_RULE_CHANGED,
                "Variable rule changed; reload"
            );
        }
    }
}
