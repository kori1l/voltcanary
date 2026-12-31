package com.voltcanary.alert.service;

import com.voltcanary.alert.domain.AlertFailure;
import com.voltcanary.alert.domain.AlertRule;
import com.voltcanary.alert.domain.AlertRulePolicy;
import com.voltcanary.alert.dto.AlertRuleTestRequest;
import com.voltcanary.alert.dto.AlertRuleTestResponse;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.alert.RuleEvaluationStatus;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Checks a rule that is not stored and evaluates it on past telemetry of a device. */
@Service
@RequiredArgsConstructor
public class AlertRulePreview {

    private final OwnedAlertRules owned;
    private final AlertRuleDefinition definition;
    private final AlertRuleChecks checks;
    private final AlertRuleEvaluationClient evaluationClient;
    private final AlertRuleViews views;
    private final Clock clock;

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public AlertRuleTestResponse test(
        String userId,
        String accountId,
        String correlationId,
        AlertRuleTestRequest request
    ) {
        owned.account(userId);
        if (request == null || request.rule() == null) {
            throw new ApplicationFailure(
                AlertFailure.ALERT_RULE_TEST_INVALID,
                "Rule test request is required"
            );
        }
        AlertRule draft = new AlertRule();
        draft.setId(UUID.randomUUID());
        draft.setAccountId(owned.account(userId));
        draft.setVersion(AlertRulePolicy.INITIAL_VERSION);
        draft.setCreatedAt(clock.instant());
        draft.setUpdatedAt(clock.instant());
        definition.applyCreate(draft, request.rule());
        checks.verify(draft, userId, null);
        if (request.deviceId() != null) {
            return evaluationClient.test(
                request.deviceId(),
                request.rule(),
                request.from(),
                request.to(),
                userId,
                correlationId
            );
        }
        String title = views.title(draft.getRuleType());
        return new AlertRuleTestResponse(
            false,
            0,
            false,
            draft.getSeverity(),
            title,
            "Rule is valid. Telemetry-backed rule preview will be evaluated by analytics" +
                " integration in the next backend step.",
            RuleEvaluationStatus.VALID_NOT_EVALUATED,
            List.of()
        );
    }
}
