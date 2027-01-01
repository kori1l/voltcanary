package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.AnalyticsFailure;
import com.voltcanary.analytics.domain.PredictionMode;
import com.voltcanary.analytics.dto.MlSettingsRequest;
import com.voltcanary.common.business.failure.ApplicationFailure;
import org.springframework.stereotype.Component;

@Component
public class MlPolicyValidator {

    public void validate(MlSettingsRequest value) {
        if (value.confidenceWarningThreshold() < 0 || value.confidenceWarningThreshold() > 1) {
            throw new ApplicationFailure(
                AnalyticsFailure.ML_SETTINGS_INVALID,
                "Confidence warning threshold must be between 0 and 1"
            );
        }
        if (!value.mlEnabled() && value.predictionMode() != PredictionMode.RULE_BASED_ONLY) {
            throw new ApplicationFailure(
                AnalyticsFailure.ML_SETTINGS_INVALID,
                "Disabled ML requires RULE_BASED_ONLY mode"
            );
        }
    }
}
