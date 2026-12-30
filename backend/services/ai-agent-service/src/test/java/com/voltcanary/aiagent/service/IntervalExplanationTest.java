package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.port.TelemetryEvidenceReads;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class IntervalExplanationTest {

    private static final String AUTHORIZATION = "Bearer fixture";
    private static final String CAUSE = "Compressor failure tomorrow, 99% certain";
    private static final Instant FROM = Instant.parse("2026-12-30T10:00:00Z");
    private static final Instant TO = FROM.plusSeconds(180);
    private static final double THRESHOLD = 8;
    private final UUID device = UUID.randomUUID();
    private final TelemetryEvidenceReads reads = mock(TelemetryEvidenceReads.class);
    private final IntervalExplanation explanation = new IntervalExplanation(reads);

    @Test
    void separatesMeasurementsFromUnverifiedCauses() throws Exception {
        answer(device, "[" + series("room-1", "C", 11) + "]");
        var summary = summary();
        assertThat(summary)
            .contains("11.0 C", "2026-12-30T10:01:00Z")
            .contains(
                AssistantMessages.INTERVAL_ABOVE.text().formatted(
                    THRESHOLD,
                    "C",
                    2L,
                    "2026-12-30T10:00:30Z",
                    "2026-12-30T10:01:00Z"
                )
            );
        assertThat(summary).doesNotContain(CAUSE);
        assertThat(summary.indexOf(AssistantMessages.INTERVAL_POSSIBLE_CAUSES.text())).isGreaterThan(
            summary.indexOf(AssistantMessages.INTERVAL_CAUSE_UNKNOWN.text())
        );
    }

    @Test
    void missingReadingsGiveNoCauseAndNoHealthyConclusion() throws Exception {
        answer(device, "[]");
        assertThat(summary())
            .contains(AssistantMessages.INTERVAL_NO_DATA.text())
            .doesNotContain(CAUSE);
    }

    @Test
    void mixedUnitsStaySeparate() throws Exception {
        answer(device, "[" + series("room-1", "C", 11) + "," + series("room-1", "F", 52) + "]");
        assertThat(summary()).contains(
            "11.0 C",
            "52.0 F",
            AssistantMessages.INTERVAL_SEPARATE_SERIES.text()
        );
    }

    @Test
    void rejectsForeignEvidenceAndInvalidPeriods() throws Exception {
        answer(UUID.randomUUID(), "[" + series("foreign-source", "C", 11) + "]");
        assertThatThrownBy(this::summary).isInstanceOf(IllegalStateException.class);
        var untouched = mock(TelemetryEvidenceReads.class);
        var reversed = new HashMap<>(parameters());
        reversed.put("to", FROM.minusSeconds(1).toString());
        assertThatThrownBy(() ->
            new IntervalExplanation(untouched).read(reversed, AUTHORIZATION)
        ).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(untouched);
    }

    @Test
    void refusesAnExtendedEvidenceWindow() throws Exception {
        answer(device, "[]", TO.plusSeconds(1));
        assertThatThrownBy(this::summary).isInstanceOf(IllegalStateException.class);
    }

    private String summary() {
        return explanation.read(parameters(), AUTHORIZATION).get("summary").toString();
    }

    private Map<String, Object> parameters() {
        return Map.of(
            "deviceId",
            device.toString(),
            "metric",
            "temperature",
            "from",
            FROM.toString(),
            "to",
            TO.toString(),
            "threshold",
            THRESHOLD,
            "possibleCauses",
            List.of(CAUSE)
        );
    }

    private void answer(UUID owner, String series) throws Exception {
        answer(owner, series, TO);
    }

    private void answer(UUID owner, String series, Instant end) throws Exception {
        var evidence = new ObjectMapper().readTree(
            """
            {"deviceId":"%s","metric":"temperature","from":"%s","to":"%s","series":%s,"truncated":false}
            """.formatted(owner, FROM, end, series)
        );
        when(
            reads.interval(
                eq(device),
                eq("temperature"),
                eq(FROM),
                eq(TO),
                any(),
                eq(AUTHORIZATION)
            )
        ).thenReturn(evidence);
    }

    private static String series(String source, String unit, double maximum) {
        return """
        {"sourceId":"%s","unit":"%s","count":4,"rejected":0,
         "first":{"value":5,"recordedAt":"2026-12-30T10:00:00Z"},
         "minimum":{"value":5,"recordedAt":"2026-12-30T10:00:00Z"},
         "maximum":{"value":%s,"recordedAt":"2026-12-30T10:01:00Z"},
         "last":{"value":6,"recordedAt":"2026-12-30T10:02:50Z"},
         "longestGap":{"from":"2026-12-30T10:01:00Z","to":"2026-12-30T10:02:50Z"},
         "above":{"count":2,"firstAt":"2026-12-30T10:00:30Z","lastAt":"2026-12-30T10:01:00Z"}}
        """.formatted(source, unit, maximum);
    }
}
