package com.voltcanary.dashboard.domain;

import com.voltcanary.common.business.dashboard.DashboardFreshnessPolicy;
import java.time.Duration;
import java.time.Instant;

/** Measurement age does not establish device connectivity or registration status. */
public final class MeasurementFreshness {

    private static final Duration DEFAULT_THRESHOLD = Duration.ofMinutes(5);
    private static final Duration MINIMUM_THRESHOLD = Duration.ofMinutes(1);
    private static final int INTERVAL_TOLERANCE_MULTIPLIER = 3;
    public static final String EVIDENCE_MEANING = "MEASUREMENT_AGE_NOT_CONNECTIVITY";

    private MeasurementFreshness() {}

    public enum State {
        MANUAL_IMPORT("manual_import"),
        SPARSE("sparse"),
        UNKNOWN("unknown"),
        FRESH("fresh"),
        STALE("stale");

        private final String wireValue;

        State(String wireValue) {
            this.wireValue = wireValue;
        }

        public String wireValue() {
            return wireValue;
        }
    }

    public enum CadenceBasis {
        DASHBOARD_DEFAULT,
        CONFIGURED_SOURCE_OR_WIDGET,
    }

    public static long thresholdSeconds(Long cadenceSeconds) {
        return cadenceSeconds == null
            ? DEFAULT_THRESHOLD.toSeconds()
            : Math.max(
                  MINIMUM_THRESHOLD.toSeconds(),
                  cadenceSeconds * INTERVAL_TOLERANCE_MULTIPLIER
              );
    }

    public static State classify(
        DashboardFreshnessPolicy policy,
        Instant measuredAt,
        Instant asOf,
        long thresholdSeconds
    ) {
        return switch (policy == null ? DashboardFreshnessPolicy.PERIODIC : policy) {
            case MANUAL -> State.MANUAL_IMPORT;
            case SPARSE -> State.SPARSE;
            case PERIODIC -> periodic(measuredAt, asOf, thresholdSeconds);
        };
    }

    private static State periodic(Instant measuredAt, Instant asOf, long thresholdSeconds) {
        if (measuredAt == null) {
            return State.UNKNOWN;
        }
        long age = Duration.between(measuredAt, asOf).getSeconds();
        return age <= thresholdSeconds ? State.FRESH : State.STALE;
    }

    public static CadenceBasis cadenceBasis(Long cadenceSeconds) {
        return cadenceSeconds == null
            ? CadenceBasis.DASHBOARD_DEFAULT
            : CadenceBasis.CONFIGURED_SOURCE_OR_WIDGET;
    }
}
