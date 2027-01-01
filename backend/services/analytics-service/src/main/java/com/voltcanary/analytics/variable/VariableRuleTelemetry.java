package com.voltcanary.analytics.variable;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.analytics.config.AnalyticsDownstreamProperties;
import com.voltcanary.analytics.config.AnalyticsInternalProperties;
import com.voltcanary.common.events.telemetry.VariableRuleSelector;
import com.voltcanary.common.web.InternalServiceToken;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class VariableRuleTelemetry {

    public record Sample(Instant timestamp, double value, int revision) {}

    public record Variable(UUID variableId, UUID dataSourceId, String unit, boolean enabled) {}

    public record Variables(List<Variable> items) {
        /** True when the rule still watches an enabled variable in the unit of its threshold. */
        public boolean active(VariableRuleSelector selector) {
            return items
                .stream()
                .filter(
                    item ->
                        selector.variableId().equals(item.variableId()) &&
                        selector.dataSourceId().equals(item.dataSourceId())
                )
                .findFirst()
                .filter(item -> item.enabled() && selector.unit().equals(item.unit()))
                .isPresent();
        }
    }

    private static final int MAX_READ_PAGES = 10;
    private static final int OBSERVATION_PAGE_ROWS = 2000;

    private final RestClient telemetry;
    private final String token;

    public VariableRuleTelemetry(
        @Qualifier("telemetryRestClientBuilder") RestClient.Builder builder,
        AnalyticsDownstreamProperties properties,
        AnalyticsInternalProperties internal
    ) {
        telemetry = builder.baseUrl(properties.getTelemetryService().getBaseUrl()).build();
        token = internal.getServiceToken();
    }

    /** Fresh metadata of all variables of a device, without permission-stale cache entries. */
    public Variables variables(UUID device) {
        Variable[] variables = telemetry
            .get()
            .uri("/internal/telemetry/devices/{id}/variables", device)
            .header(InternalServiceToken.HEADER, token)
            .retrieve()
            .body(Variable[].class);
        if (variables == null) {
            throw new IllegalStateException("Variable metadata unavailable");
        }
        return new Variables(List.of(variables));
    }

    public List<Sample> samples(
        UUID device,
        VariableRuleSelector selector,
        Instant from,
        Instant to
    ) {
        List<Sample> samples = new ArrayList<>();
        Instant cursor = null;
        for (int page = 0; page < MAX_READ_PAGES; page++) {
            Instant next = cursor;
            JsonNode response = telemetry
                .get()
                .uri(uri -> {
                    uri.path("/internal/telemetry/devices/{id}/readings")
                        .queryParam("variableId", selector.variableId())
                        .queryParam("sourceId", selector.dataSourceId())
                        .queryParam("from", from)
                        .queryParam("to", to)
                        .queryParam("limit", OBSERVATION_PAGE_ROWS);
                    if (next != null) {
                        uri.queryParam("cursor", next);
                    }
                    return uri.build(device);
                })
                .header(InternalServiceToken.HEADER, token)
                .retrieve()
                .body(JsonNode.class);
            if (response == null || !selector.unit().equals(response.path("unit").asText())) {
                throw new IllegalStateException(
                    "Variable measurements unavailable or unit mismatch"
                );
            }
            for (JsonNode point : response.path("points")) {
                samples.add(
                    new Sample(
                        Instant.parse(point.path("timestamp").asText()),
                        point.path("value").asDouble(),
                        point.path("revision").asInt()
                    )
                );
            }
            if (!response.path("hasMore").asBoolean()) {
                return samples;
            }
            Instant previous = cursor;
            cursor = Instant.parse(response.path("nextCursor").asText());
            if (previous != null && !previous.isBefore(cursor)) {
                throw new IllegalStateException("Nonadvancing measurement cursor");
            }
        }
        throw new IllegalArgumentException("Dry run exceeds 20000 observations; narrow the period");
    }
}
