package com.voltcanary.aiagent.service;

import static com.voltcanary.aiagent.service.AlertFixture.DAY;
import static com.voltcanary.aiagent.service.AlertFixture.DELAY;
import static com.voltcanary.aiagent.service.AlertFixture.NIGHT;
import static com.voltcanary.aiagent.service.AlertFixture.VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voltcanary.aiagent.orchestration.plan.DeviceReviewBlocked;
import com.voltcanary.aiagent.orchestration.plan.DeviceReviewBlocked.Reason;
import com.voltcanary.aiagent.port.AlertReads.Rule;
import com.voltcanary.common.events.alert.AlertRuleScopeType;
import com.voltcanary.common.events.alert.AlertStatus;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

class AlertReviewsTest {

    private static final String FRIDGE = "Fridge 3";
    private static final int LONGER_DELAY = 600;
    private static final AlertRuleReview.Facts FACTS = new AlertRuleReview.Facts(
        FRIDGE,
        List.of(Map.of("name", "temperatureC", "unit", "C", "displayName", "Temperature")),
        List.of(
            new AlertRecipients.Recipient(DAY, "Day shift", true),
            new AlertRecipients.Recipient(NIGHT, "Night shift", true)
        )
    );

    private final Rule rule = AlertFixture.rule(UUID.randomUUID());

    private AlertRuleReview.Reviewed change(Map<String, Object> requested, long openAlerts) {
        return AlertRuleChangeReview.prepare(rule, requested, FACTS, FRIDGE, openAlerts);
    }

    @Test
    void aLongerDelayKeepsEverythingElse() {
        var reviewed = change(Map.of(ThresholdWindowEvent.OPENING_DELAY_SECONDS, LONGER_DELAY), 0);
        assertThat(reviewed.payload())
            .containsOnlyKeys("ruleId", "expectedVersion", "config")
            .containsEntry("expectedVersion", VERSION)
            .containsEntry(
                "config",
                Map.of(
                    ThresholdWindowEvent.AUTO_RECOVERY,
                    true,
                    ThresholdWindowEvent.OPENING_DELAY_SECONDS,
                    LONGER_DELAY,
                    "keptSetting",
                    "kept"
                )
            );
        assertThat(reviewed.text())
            .contains("Delay: was “300 s”, becomes “600 s”", "other settings stay")
            .doesNotContain("closed by hand");
    }

    @Test
    void repeatedValuesAreNotShownAsChanges() {
        var reviewed = change(
            Map.of(
                "threshold",
                8,
                "thresholdUnit",
                "\u00b0C",
                "name",
                "Warm fridge",
                "enabled",
                false
            ),
            2
        );
        assertThat(reviewed.payload()).containsOnlyKeys("ruleId", "expectedVersion", "enabled");
        assertThat(reviewed.text()).contains("Switched on: was “yes”, becomes “no”", "rule: 2");
    }

    @Test
    void limitAndRecipientsShowBothValues() {
        var reviewed = change(
            Map.of(
                "threshold",
                10.5,
                AlertRuleReview.CHANNEL_IDS,
                List.of(DAY.toString(), NIGHT.toString())
            ),
            0
        );
        assertThat(reviewed.payload())
            .containsEntry("threshold", 10.5)
            .containsEntry(AlertRuleReview.CHANNEL_IDS, List.of(DAY.toString(), NIGHT.toString()));
        assertThat(reviewed.text()).contains(
            "was “temperatureC above 8 C”, becomes “temperatureC above 10.5 C”",
            "was “Day shift”, becomes “Day shift, Night shift”"
        );
    }

    @Test
    void turningRecoveryOffAlsoRemovesTheDelay() {
        assertThat(change(Map.of(ThresholdWindowEvent.AUTO_RECOVERY, false), 0).text()).contains(
            "becomes “no delay”",
            "Automatic recovery: was “yes”, becomes “no”"
        );
    }

    @Test
    void aRequestedDelayTurnsRecoveryOn() {
        var manual = AlertFixture.rule(rule.id(), Map.of(), AlertRuleScopeType.DEVICE);
        var reviewed = AlertRuleChangeReview.prepare(
            manual,
            Map.of(
                ThresholdWindowEvent.OPENING_DELAY_SECONDS,
                LONGER_DELAY,
                ThresholdWindowEvent.AUTO_RECOVERY,
                false
            ),
            FACTS,
            FRIDGE,
            0
        );
        assertThat(reviewed.text()).contains(
            "becomes “600 s”",
            "Automatic recovery: was “no”, becomes “yes”"
        );
    }

    @Test
    void impossibleOrEmptyChangesAskInsteadOfPreparing() {
        blocked(Reason.RULE_ALREADY_SET, () ->
            change(Map.of(ThresholdWindowEvent.OPENING_DELAY_SECONDS, DELAY), 0)
        );
        blocked(Reason.RULE_METRIC_UNAVAILABLE, () ->
            change(Map.of("metric", "pressure", "threshold", 2), 0)
        );
        blocked(Reason.RULE_THRESHOLD_REQUIRED, () -> change(Map.of("metric", "pressure"), 0));
        blocked(Reason.RULE_UNIT_MISMATCH, () ->
            change(Map.of("threshold", 50, "thresholdUnit", "F"), 0)
        );
        var wide = AlertFixture.rule(rule.id(), Map.of(), AlertRuleScopeType.FLEET);
        blocked(Reason.RULE_CHANGE_RECOVERY_UNAVAILABLE, () ->
            AlertRuleChangeReview.prepare(
                wide,
                Map.of(ThresholdWindowEvent.OPENING_DELAY_SECONDS, DELAY),
                FACTS,
                FRIDGE,
                0
            )
        );
        var variable = AlertFixture.rule(
            rule.id(),
            Map.of("variable", Map.of()),
            AlertRuleScopeType.DEVICE
        );
        blocked(Reason.RULE_EDITOR_REQUIRED, () ->
            AlertRuleChangeReview.prepare(variable, Map.of("enabled", false), FACTS, FRIDGE, 0)
        );
    }

    @Test
    void actionsOnAnAlertStateTheirEffects() {
        var open = AlertFixture.alert(UUID.randomUUID(), rule.id(), AlertStatus.OPEN);
        assertThat(AlertActionReview.acknowledge(open, FRIDGE)).contains(
            "Fridge is warm",
            FRIDGE,
            "stays active"
        );
        assertThat(AlertActionReview.resolve(open, FRIDGE, null, true)).contains(
            "Reason: not given",
            "recipients get no notification",
            "only after the value has returned to normal"
        );
        assertThat(AlertActionReview.resolve(open, FRIDGE, "door was open", false))
            .contains("Reason: door was open")
            .doesNotContain("returned to normal");
    }

    @Test
    void anAlertAlreadyInTheRequestedStateNeedsNoReview() {
        var taken = AlertFixture.alert(UUID.randomUUID(), rule.id(), AlertStatus.ACKNOWLEDGED);
        var closed = AlertFixture.alert(UUID.randomUUID(), rule.id(), AlertStatus.RESOLVED);
        blocked(Reason.ALERT_ALREADY_ACKNOWLEDGED, () ->
            AlertActionReview.acknowledge(taken, FRIDGE)
        );
        blocked(Reason.ALERT_ALREADY_CLOSED, () -> AlertActionReview.acknowledge(closed, FRIDGE));
        blocked(Reason.ALERT_ALREADY_CLOSED, () ->
            AlertActionReview.resolve(closed, FRIDGE, null, false)
        );
    }

    private static void blocked(Reason reason, ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(DeviceReviewBlocked.class, blocked -> {
            assertThat(blocked.reason()).isEqualTo(reason);
            assertThat(blocked.reply()).isNotBlank().doesNotContain("%s");
        });
    }
}
