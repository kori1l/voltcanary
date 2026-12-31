package com.voltcanary.alert.service;

import com.voltcanary.alert.access.AlertAccessService;
import com.voltcanary.alert.access.ConfigurationAccount;
import com.voltcanary.alert.domain.AlertFailure;
import com.voltcanary.alert.domain.AlertRule;
import com.voltcanary.alert.repository.AlertRuleRepository;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.security.OrganizationCapability;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Finds the account of the actor and the rules that belong to it. */
@Component
@RequiredArgsConstructor
class OwnedAlertRules {

    private final AlertRuleRepository repository;
    private final AlertAccessService access;

    UUID account(String userId) {
        return ConfigurationAccount.resolve(access, userId, OrganizationCapability.RULES);
    }

    AlertRule required(UUID id, String userId) {
        return repository
            .findByIdAndAccountId(id, account(userId))
            .orElseThrow(() ->
                new ApplicationFailure(AlertFailure.ALERT_RULE_NOT_FOUND, "Alert rule not found")
            );
    }
}
