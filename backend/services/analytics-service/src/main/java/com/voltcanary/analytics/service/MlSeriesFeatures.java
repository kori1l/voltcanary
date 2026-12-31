package com.voltcanary.analytics.service;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Map;

/** The features that depend only on the values and times of one series, for every dataset source. */
final class MlSeriesFeatures {

    private MlSeriesFeatures() {}

    /** The rolling window ends with the described sample; the first sample precedes itself. */
    record Sample(double[] window, double baselineMean, Instant previousAt, Instant at) {
        double value() {
            return window[window.length - 1];
        }
    }

    static void append(Map<String, Object> features, MlFeatureConfig config, Sample sample) {
        var families = config.enabledFeatureFamilies();
        if (families.contains("rolling_stats")) {
            features.put("rollingMean", mean(sample.window()));
            features.put("rollingMin", Arrays.stream(sample.window()).min().orElse(sample.value()));
            features.put("rollingMax", Arrays.stream(sample.window()).max().orElse(sample.value()));
            features.put("rollingStddev", stddev(sample.window()));
        }
        if (families.contains("baseline_deviation")) {
            features.put(
                "baselineDeviationRatio",
                sample.baselineMean() == 0 ? 0 : sample.value() / sample.baselineMean()
            );
        }
        if (families.contains("missing_data")) {
            long gap = Duration.between(sample.previousAt(), sample.at()).toSeconds();
            features.put("missingGapFlag", gap > config.missingGapSeconds());
            features.put("samplingGapSeconds", Math.max(0, gap));
        }
        if (families.contains("time")) {
            var utc = sample.at().atZone(ZoneOffset.UTC);
            features.put("hourOfDay", utc.getHour());
            features.put("dayOfWeek", utc.getDayOfWeek().getValue());
        }
    }

    private static double mean(double[] values) {
        return Arrays.stream(values).average().orElse(0);
    }

    private static double stddev(double[] values) {
        double mean = mean(values);
        return Math.sqrt(
            Arrays.stream(values)
                .map(value -> Math.pow(value - mean, 2))
                .average()
                .orElse(0)
        );
    }
}
