package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.port.TelemetryEvidenceReads;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Reports stored values for a stated interval. Causes are listed only as unverified ideas. */
@RequiredArgsConstructor
public final class IntervalExplanation {

    private static final String INVALID_INTERVAL = "TELEMETRY_INTERVAL_INVALID";
    private static final int MAX_CAUSES = 3;
    private static final int MAX_CAUSE_CHARACTERS = 200;
    private static final String LINE = "\n";

    private final TelemetryEvidenceReads telemetry;

    public record Request(
        UUID device,
        String metric,
        Instant from,
        Instant to,
        Double threshold,
        List<String> causes
    ) {
        static Request from(Map<String, Object> parameters) {
            var from = instant(parameters.get("from"));
            var to = instant(parameters.get("to"));
            if (!from.isBefore(to)) {
                throw new IllegalArgumentException(INVALID_INTERVAL);
            }
            return new Request(
                UUID.fromString(String.valueOf(parameters.get("deviceId"))),
                parameters.get("metric").toString(),
                from,
                to,
                parameters.get("threshold") instanceof Number limit ? limit.doubleValue() : null,
                causes(parameters.get("possibleCauses"))
            );
        }

        private static Instant instant(Object value) {
            try {
                return Instant.parse(String.valueOf(value));
            } catch (DateTimeParseException invalid) {
                throw new IllegalArgumentException(INVALID_INTERVAL, invalid);
            }
        }

        private static List<String> causes(Object value) {
            if (!(value instanceof List<?> proposed)) {
                return List.of();
            }
            return proposed
                .stream()
                .map(String::valueOf)
                .map(cause -> cause.replaceAll("\\s+", " ").trim())
                .filter(cause -> !cause.isEmpty() && cause.length() <= MAX_CAUSE_CHARACTERS)
                .limit(MAX_CAUSES)
                .toList();
        }
    }

    public Map<String, Object> read(Map<String, Object> parameters, String authorization) {
        if (parameters.get("metric") == null) {
            return Map.of("summary", AssistantMessages.INTERVAL_NO_DATA.text());
        }
        var request = Request.from(parameters);
        var evidence = telemetry.interval(
            request.device(),
            request.metric(),
            request.from(),
            request.to(),
            request.threshold(),
            authorization
        );
        if (
            evidence == null ||
            !request.device().toString().equals(evidence.path("deviceId").asText()) ||
            !request.metric().equals(evidence.path("metric").asText()) ||
            !evidence.path("series").isArray()
        ) {
            throw new IllegalStateException("Interval evidence does not match the request");
        }
        return Map.of("intervalEvidence", evidence, "summary", describe(request, evidence));
    }

    private static String describe(Request request, JsonNode evidence) {
        var text = new ArrayList<String>();
        text.add(
            AssistantMessages.INTERVAL_TITLE.text().formatted(
                request.metric(),
                evidence.path("from").asText(),
                evidence.path("to").asText()
            )
        );
        boolean observed = false;
        for (var series : evidence.path("series")) {
            observed |= series.path("count").asLong() > 0;
            describe(request, series, text);
        }
        if (!observed) {
            text.add(AssistantMessages.INTERVAL_NO_DATA.text());
            return String.join(LINE, text);
        }
        if (evidence.path("series").size() > 1) {
            text.add(AssistantMessages.INTERVAL_SEPARATE_SERIES.text());
        }
        if (evidence.path("truncated").asBoolean()) {
            text.add(AssistantMessages.INTERVAL_TRUNCATED.text());
        }
        text.add(AssistantMessages.INTERVAL_CAUSE_UNKNOWN.text());
        if (!request.causes().isEmpty()) {
            text.add(
                AssistantMessages.INTERVAL_POSSIBLE_CAUSES.text().formatted(
                    String.join("; ", request.causes())
                )
            );
        }
        return String.join(LINE, text);
    }

    private static void describe(Request request, JsonNode series, List<String> text) {
        String unit = series.path("unit").asText();
        if (series.path("count").asLong() > 0) {
            text.add(
                AssistantMessages.INTERVAL_VALUES.text().formatted(
                    series.path("sourceId").asText(),
                    series.path("count").asLong(),
                    point(series.path("first"), unit),
                    point(series.path("minimum"), unit),
                    point(series.path("maximum"), unit),
                    point(series.path("last"), unit)
                )
            );
            var gap = series.path("longestGap");
            var from = Instant.parse(gap.path("from").asText());
            var to = Instant.parse(gap.path("to").asText());
            text.add(
                AssistantMessages.INTERVAL_LONGEST_GAP.text().formatted(
                    Duration.between(from, to).toSeconds(),
                    from,
                    to
                )
            );
            threshold(request, series.path("above"), unit, text);
        }
        if (series.path("rejected").asLong() > 0) {
            text.add(
                AssistantMessages.INTERVAL_REJECTED.text().formatted(
                    series.path("rejected").asLong()
                )
            );
        }
    }

    private static void threshold(Request request, JsonNode above, String unit, List<String> text) {
        if (request.threshold() == null || !above.isObject()) {
            return;
        }
        text.add(
            above.path("count").asLong() == 0
                ? AssistantMessages.INTERVAL_NOT_ABOVE.text().formatted(request.threshold(), unit)
                : AssistantMessages.INTERVAL_ABOVE.text().formatted(
                      request.threshold(),
                      unit,
                      above.path("count").asLong(),
                      above.path("firstAt").asText(),
                      above.path("lastAt").asText()
                  )
        );
    }

    private static String point(JsonNode point, String unit) {
        return AssistantMessages.INTERVAL_POINT.text().formatted(
            Double.toString(point.path("value").doubleValue()),
            unit,
            point.path("recordedAt").asText()
        );
    }
}
