package com.voltcanary.analytics;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;

import com.voltcanary.analytics.telemetry.TelemetryChartResponse;
import com.voltcanary.analytics.telemetry.TelemetryClient;
import com.voltcanary.analytics.telemetry.TelemetryMetricResponse;
import com.voltcanary.analytics.telemetry.TelemetrySeries;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Lets a test describe telemetry by single series while the code reads it in batches. */
final class TelemetryClientStubs {

    private TelemetryClientStubs() {}

    /** A series without a stub is missing in the answer, like a series telemetry does not know. */
    static TelemetryClient answerBatches(TelemetryClient mock) {
        when(mock.readings(anyCollection(), any(), any())).thenAnswer(call -> {
            Map<TelemetrySeries, TelemetryChartResponse> found = new HashMap<>();
            for (TelemetrySeries series : call.<Collection<TelemetrySeries>>getArgument(0)) {
                var chart = mock.readings(
                    series.deviceId(),
                    series.metric(),
                    call.getArgument(1),
                    call.getArgument(2)
                );
                if (chart != null) {
                    found.put(series, chart);
                }
            }
            return found;
        });
        when(mock.metrics(anyCollection())).thenAnswer(call -> {
            Map<UUID, List<TelemetryMetricResponse>> found = new HashMap<>();
            for (UUID device : call.<Collection<UUID>>getArgument(0)) {
                found.put(device, mock.metrics(device, null, null));
            }
            return found;
        });
        return mock;
    }
}
