package com.voltcanary.analytics.repository;

/** Tables with a retention period, each with the column that holds the age of a row. */
public enum RetainedHistory {
    BASELINES("device_baselines", "calculated_at"),
    FEATURE_SETS("feature_sets", "window_end"),
    PREDICTIONS("prediction_results", "created_at"),
    ANOMALIES("anomalies", "detected_at"),
    RISK_SCORES("risk_scores", "calculated_at"),
    RECOMMENDATIONS("recommendations", "created_at"),
    JOBS("analytics_jobs", "created_at");

    private final String table;
    private final String ageColumn;

    RetainedHistory(String table, String ageColumn) {
        this.table = table;
        this.ageColumn = ageColumn;
    }

    String deleteStatement() {
        return "DELETE FROM " + table + " WHERE " + ageColumn + " < ?";
    }
}
