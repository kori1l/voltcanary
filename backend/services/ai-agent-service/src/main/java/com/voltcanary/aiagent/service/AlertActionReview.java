package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.i18n.AlertMessages;
import com.voltcanary.aiagent.orchestration.plan.DeviceReviewBlocked;
import com.voltcanary.aiagent.orchestration.plan.DeviceReviewBlocked.Reason;
import com.voltcanary.aiagent.port.AlertReads.Alert;
import com.voltcanary.common.events.alert.AlertStatus;
import java.util.ArrayList;
import java.util.List;

/** States what an action on one alert will change and what it will not. */
final class AlertActionReview {

    private AlertActionReview() {}

    static String acknowledge(Alert alert, String device) {
        if (alert.status() != AlertStatus.OPEN) {
            throw blocked(
                alert.status() == AlertStatus.RESOLVED
                    ? Reason.ALERT_ALREADY_CLOSED
                    : Reason.ALERT_ALREADY_ACKNOWLEDGED,
                alert
            );
        }
        var text = facts(alert, device);
        text.add(AlertMessages.ALERT_REVIEW_ACKNOWLEDGE.text());
        return String.join(AlertWording.LINE, text);
    }

    static String resolve(Alert alert, String device, Object reason, boolean ruleRecovers) {
        if (alert.status() == AlertStatus.RESOLVED) {
            throw blocked(Reason.ALERT_ALREADY_CLOSED, alert);
        }
        var text = facts(alert, device);
        text.add(
            reason == null
                ? AlertMessages.ALERT_REVIEW_NO_REASON.text()
                : AlertMessages.ALERT_REVIEW_REASON.text().formatted(reason)
        );
        text.add(AlertMessages.ALERT_REVIEW_RESOLVE.text());
        if (ruleRecovers) {
            text.add(AlertMessages.ALERT_REVIEW_REOPENS_AFTER_RECOVERY.text());
        }
        return String.join(AlertWording.LINE, text);
    }

    private static List<String> facts(Alert alert, String device) {
        var text = new ArrayList<String>();
        text.add(
            AlertMessages.ALERT_EXPLAIN_TITLE.text().formatted(
                alert.title(),
                device,
                AlertWording.severity(alert.severity())
            )
        );
        text.add(AlertMessages.ALERT_EXPLAIN_STATE.text().formatted(AlertWording.lifecycle(alert)));
        return text;
    }

    private static DeviceReviewBlocked blocked(Reason reason, Alert alert) {
        return new DeviceReviewBlocked(reason, List.of(), alert.title());
    }
}
