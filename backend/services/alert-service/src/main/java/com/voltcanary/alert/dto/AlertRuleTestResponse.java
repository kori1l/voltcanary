package com.voltcanary.alert.dto;

import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.alert.RuleEvaluationStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AlertRuleTestResponse(
    boolean matched,
    int matchCount,
    boolean wouldCreateAlert,
    AlertSeverity severity,
    String previewTitle,
    String previewDescription,
    RuleEvaluationStatus evaluationStatus,
    List<AlertRuleTestEvidence> evidence
) {
    public record AlertRuleTestEvidence(
        Instant timestamp,
        String metric,
        Double value,
        Double threshold,
        UUID alertId
    ) {}
}
