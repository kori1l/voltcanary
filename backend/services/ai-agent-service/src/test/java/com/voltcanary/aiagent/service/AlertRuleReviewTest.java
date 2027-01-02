package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voltcanary.aiagent.i18n.AlertMessages;
import com.voltcanary.aiagent.orchestration.plan.DeviceReviewBlocked;
import com.voltcanary.aiagent.orchestration.plan.DeviceReviewBlocked.Reason;
import com.voltcanary.aiagent.service.AlertRecipients.Recipient;
import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertRuleType;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AlertRuleReviewTest {

    private static final int DELAY_SECONDS = 120;
    private static final Recipient DAY = new Recipient(UUID.randomUUID(), "Day shift", true);
    private static final Recipient NIGHT = new Recipient(UUID.randomUUID(), "Night shift", true);
    private static final Recipient OLD = new Recipient(UUID.randomUUID(), "Old phone", false);
    private static final AlertRuleReview.Facts FACTS = facts(
        List.of(Map.of("name", "temperatureC", "unit", "\u00b0C", "displayName", "Temperature"))
    );

    @Test
    void anUnnamedSeverityIsFixedInTheReviewBecauseTheOwnerRequiresIt() {
        var proposed = new HashMap<>(
            rule(Map.of(AlertRuleReview.CHANNEL_IDS, List.of(DAY.id().toString())))
        );
        proposed.remove("severity");
        var reviewed = AlertRuleReview.prepare(proposed, FACTS);
        assertThat(reviewed.payload()).containsEntry("severity", AlertSeverity.WARNING.name());
        assertThat(reviewed.text()).contains("Severity: warning");
    }

    @Test
    void reviewNamesEveryFactAndFixesRecipients() {
        var reviewed = AlertRuleReview.prepare(
            rule(
                Map.of(
                    AlertRuleReview.CHANNEL_IDS,
                    List.of(DAY.id().toString(), NIGHT.id().toString()),
                    ThresholdWindowEvent.OPENING_DELAY_SECONDS,
                    DELAY_SECONDS
                )
            ),
            FACTS
        );
        assertThat(reviewed.payload())
            .containsEntry("thresholdUnit", "\u00b0C")
            .containsEntry(
                AlertRuleReview.CHANNEL_IDS,
                List.of(DAY.id().toString(), NIGHT.id().toString())
            )
            .containsEntry(
                "config",
                Map.of(
                    ThresholdWindowEvent.AUTO_RECOVERY,
                    true,
                    ThresholdWindowEvent.OPENING_DELAY_SECONDS,
                    DELAY_SECONDS
                )
            )
            .doesNotContainKeys(
                ThresholdWindowEvent.AUTO_RECOVERY,
                ThresholdWindowEvent.OPENING_DELAY_SECONDS
            );
        assertThat(reviewed.text()).contains(
            "Freezer 1",
            "temperatureC",
            "8",
            "\u00b0C",
            Integer.toString(DELAY_SECONDS),
            "Day shift, Night shift",
            AlertMessages.RULE_REVIEW_RECOVERS.text()
        );
    }

    @Test
    void everyoneMeansTheChannelsEnabledAtReviewTime() {
        var reviewed = AlertRuleReview.prepare(
            rule(Map.of(AlertRuleReview.ALL_CHANNELS, true)),
            FACTS
        );
        assertThat(reviewed.payload())
            .containsEntry(
                AlertRuleReview.CHANNEL_IDS,
                List.of(DAY.id().toString(), NIGHT.id().toString())
            )
            .doesNotContainKey(AlertRuleReview.ALL_CHANNELS);
    }

    @Test
    void missingUnknownAndDisabledRecipientsAreAskedNotBroadcast() {
        blocked(Map.of(), FACTS, Reason.RULE_RECIPIENTS_REQUIRED);
        blocked(
            Map.of(
                AlertRuleReview.CHANNEL_IDS,
                List.of(DAY.id().toString(), UUID.randomUUID().toString())
            ),
            FACTS,
            Reason.RULE_RECIPIENTS_REQUIRED
        );
        blocked(
            Map.of(AlertRuleReview.CHANNEL_IDS, List.of(OLD.id().toString())),
            FACTS,
            Reason.RULE_RECIPIENT_DISABLED
        );
    }

    @Test
    void anotherUnitOrMetricIsNeverConvertedSilently() {
        var everyone = Map.<String, Object>of(AlertRuleReview.ALL_CHANNELS, true);
        var fahrenheit = new HashMap<>(everyone);
        fahrenheit.put("thresholdUnit", "\u00b0F");
        blocked(fahrenheit, FACTS, Reason.RULE_UNIT_MISMATCH);
        var other = new HashMap<>(everyone);
        other.put("metric", "humidity");
        blocked(other, FACTS, Reason.RULE_METRIC_UNAVAILABLE);
        var offline = AlertRuleReview.prepare(rule(everyone), facts(List.of()));
        assertThat(offline.text()).contains(AlertMessages.RULE_REVIEW_UNIT_UNCHECKED.text());
    }

    @Test
    void delayTurnsRecoveryOnAndNeedsALimitOnOneDevice() {
        var values = new HashMap<String, Object>(Map.of(AlertRuleReview.ALL_CHANNELS, true));
        values.put(ThresholdWindowEvent.OPENING_DELAY_SECONDS, DELAY_SECONDS);
        values.put(ThresholdWindowEvent.AUTO_RECOVERY, false);
        var delayed = AlertRuleReview.prepare(rule(values), FACTS);
        assertThat(delayed.payload()).containsEntry(
            "config",
            Map.of(
                ThresholdWindowEvent.AUTO_RECOVERY,
                true,
                ThresholdWindowEvent.OPENING_DELAY_SECONDS,
                DELAY_SECONDS
            )
        );
        assertThat(delayed.text()).contains(AlertMessages.RULE_REVIEW_RECOVERS.text());
        var everyDevice = new AlertRuleReview.Facts(null, List.of(), FACTS.channels());
        blocked(values, everyDevice, Reason.RULE_RECOVERY_UNAVAILABLE);
        var unlimited = rule(Map.of(AlertRuleReview.ALL_CHANNELS, true));
        unlimited.remove("threshold");
        assertThatThrownBy(() -> AlertRuleReview.prepare(unlimited, FACTS)).isInstanceOfSatisfying(
            DeviceReviewBlocked.class,
            blocked -> assertThat(blocked.reason()).isEqualTo(Reason.RULE_THRESHOLD_REQUIRED)
        );
    }

    private static void blocked(
        Map<String, Object> values,
        AlertRuleReview.Facts facts,
        Reason reason
    ) {
        assertThatThrownBy(() ->
            AlertRuleReview.prepare(rule(values), facts)
        ).isInstanceOfSatisfying(DeviceReviewBlocked.class, blocked ->
            assertThat(blocked.reason()).isEqualTo(reason)
        );
    }

    private static AlertRuleReview.Facts facts(List<Map<String, String>> metrics) {
        return new AlertRuleReview.Facts("Freezer 1", metrics, List.of(DAY, NIGHT, OLD));
    }

    private static Map<String, Object> rule(Map<String, Object> values) {
        var rule = new HashMap<String, Object>(
            Map.of(
                "name",
                "Warm freezer",
                "metric",
                "temperatureC",
                "ruleType",
                AlertRuleType.THRESHOLD.name(),
                "conditionType",
                AlertRuleConditionType.ABOVE_THRESHOLD.name(),
                "threshold",
                8
            )
        );
        rule.putAll(values);
        return rule;
    }
}
