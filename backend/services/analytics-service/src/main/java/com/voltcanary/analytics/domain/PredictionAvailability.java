package com.voltcanary.analytics.domain;

/** Analytics availability decision before applying the independent inference-service status. */
public enum PredictionAvailability {
    DISABLED,
    CANARY_NOT_INCLUDED,
    INCOMPATIBLE_MODEL,
    SUPPRESSED_MAINTENANCE,
    UNAVAILABLE,
    AVAILABLE;

    public PredictionFallbackReason fallbackReason(
        PredictionFallbackReason compatibilityReason,
        MlPolicyFallbackReason policyReason
    ) {
        return switch (this) {
            case DISABLED -> PredictionFallbackReason.ML_DISABLED;
            case CANARY_NOT_INCLUDED -> PredictionFallbackReason.CANARY_NOT_INCLUDED;
            case INCOMPATIBLE_MODEL -> compatibilityReason;
            case SUPPRESSED_MAINTENANCE -> PredictionFallbackReason.MAINTENANCE_SUPPRESSED;
            case UNAVAILABLE -> policyReason == null
                ? PredictionFallbackReason.ML_UNAVAILABLE_OR_BASELINE_FALLBACK
                : PredictionFallbackReason.fromPolicy(policyReason);
            case AVAILABLE -> PredictionFallbackReason.NONE;
        };
    }
}
