package com.voltcanary.analytics.domain;

/** Levels of the deterministic device risk score. */
public enum RiskLevel {
    LOW(30),
    MEDIUM(60),
    HIGH(80),
    CRITICAL(Integer.MAX_VALUE);

    private final int highestScore;

    RiskLevel(int highestScore) {
        this.highestScore = highestScore;
    }

    public static RiskLevel of(int score) {
        for (RiskLevel level : values()) {
            if (score <= level.highestScore) {
                return level;
            }
        }
        return CRITICAL;
    }
}
