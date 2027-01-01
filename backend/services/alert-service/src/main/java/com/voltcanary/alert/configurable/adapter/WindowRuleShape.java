package com.voltcanary.alert.configurable.adapter;

/** Kind of the finished window, with the reasons it gives when an alert is corrected. */
enum WindowRuleShape {
    AGGREGATE("AGGREGATE_THRESHOLD_NO_LONGER_MET", "AGGREGATE_THRESHOLD_CONFIRMED"),
    COUNT("COUNT_THRESHOLD_NO_LONGER_MET", "COUNT_THRESHOLD_CONFIRMED"),
    INTERVAL("INTERVAL_THRESHOLD_NO_LONGER_MET", "INTERVAL_THRESHOLD_CONFIRMED"),
    SUSTAINED("SUSTAINED_EPISODE_REMOVED", "SUSTAINED_EPISODE_CONFIRMED"),
    SESSION("SESSION_WITNESS_CONFIRMED", "SESSION_ABSENCE_CONFIRMED");

    private final String retractionReason;
    private final String reopeningReason;

    WindowRuleShape(String retractionReason, String reopeningReason) {
        this.retractionReason = retractionReason;
        this.reopeningReason = reopeningReason;
    }

    String retractionReason() {
        return retractionReason;
    }

    String reopeningReason() {
        return reopeningReason;
    }
}
