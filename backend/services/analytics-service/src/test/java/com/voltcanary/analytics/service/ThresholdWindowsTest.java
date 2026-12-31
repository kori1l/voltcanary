package com.voltcanary.analytics.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.analytics.dto.AlertRuleSnapshot;
import com.voltcanary.analytics.telemetry.TelemetryChartResponse;
import com.voltcanary.analytics.telemetry.TelemetryChartResponse.Point;
import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertRuleType;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent.Observation;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ThresholdWindowsTest {

    private static final String METRIC = "temperatureC";
    private static final Instant START = Instant.parse("2026-12-30T12:00:00Z");
    private static final Instant SPIKE = Instant.parse("2026-12-30T12:01:00Z");
    private static final Instant END = Instant.parse("2026-12-30T12:02:00Z");
    private final UUID device = UUID.randomUUID();
    private final AlertRuleSnapshot rule = new AlertRuleSnapshot(
        UUID.randomUUID(),
        AlertRuleType.THRESHOLD,
        true,
        METRIC,
        AlertRuleConditionType.ABOVE_THRESHOLD,
        BigDecimal.valueOf(8),
        null,
        null,
        AlertSeverity.WARNING,
        null,
        null,
        1,
        "°C",
        Map.of(ThresholdWindowEvent.AUTO_RECOVERY, true),
        START.minusSeconds(1)
    );

    @Test
    void orderedTransitionsSurviveCoalescedRecalculationAndMixedSamples() {
        var chart = new TelemetryChartResponse(
            device,
            METRIC,
            List.of(
                new Point(END, 4),
                new Point(START, 4),
                new Point(SPIKE, 9),
                new Point(SPIKE, 4),
                new Point(END.plusSeconds(1), 9),
                new Point(rule.updatedAt(), 9)
            )
        );
        assertThat(ThresholdWindows.changes(rule, device, chart, END)).containsExactly(
            new Observation(START, false),
            new Observation(SPIKE, true),
            new Observation(END, false)
        );
        assertThat(ThresholdWindows.changes(rule, UUID.randomUUID(), chart, END)).isEmpty();
        assertThat(ThresholdWindows.changes(rule, device, null, END)).isEmpty();
        assertThat(
            ThresholdWindows.changes(
                rule,
                device,
                new TelemetryChartResponse(device, METRIC, List.of(new Point(END, Double.NaN))),
                END
            )
        ).isEmpty();
    }

    @Test
    void delayOpensOnlyAfterEveryReadingStayedOutsideTheLimit() {
        var delayed = new AlertRuleSnapshot(
            rule.id(),
            AlertRuleType.THRESHOLD,
            true,
            METRIC,
            AlertRuleConditionType.ABOVE_THRESHOLD,
            BigDecimal.valueOf(8),
            null,
            null,
            AlertSeverity.WARNING,
            null,
            null,
            1,
            "°C",
            Map.of(
                ThresholdWindowEvent.AUTO_RECOVERY,
                true,
                ThresholdWindowEvent.OPENING_DELAY_SECONDS,
                60
            ),
            START.minusSeconds(1)
        );
        var shortSpike = new TelemetryChartResponse(
            device,
            METRIC,
            List.of(
                new Point(START, 4),
                new Point(START.plusSeconds(30), 9),
                new Point(SPIKE, 4),
                new Point(END, 9)
            )
        );
        assertThat(ThresholdWindows.changes(delayed, device, shortSpike, END)).containsExactly(
            new Observation(START, false)
        );
        var longSpike = new TelemetryChartResponse(
            device,
            METRIC,
            List.of(
                new Point(START, 9),
                new Point(START.plusSeconds(30), 9),
                new Point(SPIKE, 9),
                new Point(END, 4)
            )
        );
        assertThat(ThresholdWindows.changes(delayed, device, longSpike, END)).containsExactly(
            new Observation(SPIKE, true),
            new Observation(END, false)
        );
    }
}
