package com.voltcanary.analytics.dto;

import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.alert.RuleEvaluationStatus;
import java.time.Instant;
import java.util.List;

public record RuleEvaluationResponse(
    boolean matched,
    int matchCount,
    boolean wouldCreateAlert,
    AlertSeverity severity,
    String previewTitle,
    String previewDescription,
    RuleEvaluationStatus evaluationStatus,
    List<Evidence> evidence
) {
    public record Evidence(
        Instant timestamp,
        String metric,
        Double value,
        Double threshold,
        String alertId
    ) {}
}
