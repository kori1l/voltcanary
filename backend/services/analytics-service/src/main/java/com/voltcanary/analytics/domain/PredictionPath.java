package com.voltcanary.analytics.domain;

/** Execution evidence path, independent of deployment configuration and inference status. */
public enum PredictionPath {
    SHADOW,
    ACTIVE,
    CANARY,
    DISABLED,
    FALLBACK;

    public static PredictionPath fromDeployment(MlDeploymentMode mode) {
        return switch (mode) {
            case SHADOW -> SHADOW;
            case ACTIVE -> ACTIVE;
            case CANARY -> CANARY;
            case DISABLED -> DISABLED;
        };
    }
}
