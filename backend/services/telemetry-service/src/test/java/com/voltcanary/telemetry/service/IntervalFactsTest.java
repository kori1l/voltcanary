package com.voltcanary.telemetry.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.telemetry.domain.QualityFlag;
import com.voltcanary.telemetry.domain.TelemetryMeasurement;
import com.voltcanary.telemetry.dto.IntervalEvidence.Gap;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class IntervalFactsTest {

    private static final Instant FROM = Instant.parse("2026-12-30T10:00:00Z");
    private static final Instant TO = FROM.plusSeconds(180);
    private static final double THRESHOLD = 8;

    @Test
    void reportsExactValuesThresholdPeriodAndLongestGap() {
        var series = IntervalFacts.describe(
            List.of(reading(0, 5), reading(30, 9), reading(60, 11), reading(170, 6)),
            FROM,
            TO,
            THRESHOLD
        ).getFirst();

        assertThat(series.minimum().value()).isEqualTo(5);
        assertThat(series.maximum().recordedAt()).isEqualTo(FROM.plusSeconds(60));
        assertThat(series.above().count()).isEqualTo(2);
        assertThat(series.above().firstAt()).isEqualTo(FROM.plusSeconds(30));
        assertThat(series.above().lastAt()).isEqualTo(FROM.plusSeconds(60));
        assertThat(series.longestGap()).isEqualTo(
            new Gap(FROM.plusSeconds(60), FROM.plusSeconds(170))
        );
    }

    @Test
    void keepsUnitsAndSourcesApart() {
        var facts = IntervalFacts.describe(
            List.of(
                reading("a", "C", 0, 5, QualityFlag.OK),
                reading("a", "F", 1, 41, QualityFlag.OK),
                reading("b", "C", 2, 6, QualityFlag.OK)
            ),
            FROM,
            TO,
            null
        );
        assertThat(facts)
            .hasSize(3)
            .allMatch(series -> series.count() == 1);
        assertThat(facts).allMatch(series -> series.above() == null);
    }

    @Test
    void rejectedValuesAreCountedButNeverDescribed() {
        assertThat(IntervalFacts.describe(List.of(), FROM, TO, THRESHOLD)).isEmpty();
        var series = IntervalFacts.describe(
            List.of(reading("a", "C", 5, 99, QualityFlag.OUT_OF_RANGE)),
            FROM,
            TO,
            THRESHOLD
        ).getFirst();
        assertThat(series.count()).isZero();
        assertThat(series.rejected()).isOne();
        assertThat(series.maximum()).isNull();
        assertThat(series.longestGap()).isEqualTo(new Gap(FROM, TO));
    }

    private static TelemetryMeasurement reading(long second, double value) {
        return reading("a", "C", second, value, QualityFlag.OK);
    }

    private static TelemetryMeasurement reading(
        String source,
        String unit,
        long second,
        double value,
        QualityFlag quality
    ) {
        var at = FROM.plusSeconds(second);
        return new TelemetryMeasurement(
            UUID.randomUUID(),
            source,
            at,
            "temperature",
            value,
            unit,
            quality,
            at,
            at
        );
    }
}
