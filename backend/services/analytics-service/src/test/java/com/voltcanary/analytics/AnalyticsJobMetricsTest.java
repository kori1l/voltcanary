package com.voltcanary.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.voltcanary.analytics.domain.AnalyticsJob;
import com.voltcanary.analytics.service.AnalyticsJobRunner;
import com.voltcanary.analytics.service.AnalyticsJobState;
import com.voltcanary.analytics.service.AnalyticsRecalculationService;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import java.time.Clock;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AnalyticsJobMetricsTest {

    @Test
    void successAndFailureRemainVisibleInTheSamePrometheusRegistry() {
        var state = mock(AnalyticsJobState.class);
        var recalculation = mock(AnalyticsRecalculationService.class);
        var result = mock(AnalyticsRecalculationService.RecalculationResult.class);
        var job = new AnalyticsJob();
        job.setId(UUID.randomUUID());
        job.setDeviceId(UUID.randomUUID());
        when(state.start(job.getId(), null)).thenReturn(job);
        when(recalculation.recalculate(any(), any(), any()))
            .thenReturn(result)
            .thenThrow(new IllegalStateException("private provider body"));
        var registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        try {
            var runner = new AnalyticsJobRunner(state, recalculation, registry, Clock.systemUTC());
            runner.run(job.getId());
            runner.run(job.getId());
            assertThat(registry.scrape())
                .contains("analytics_jobs_completed_total{status=\"completed\"} 1.0")
                .contains("analytics_jobs_completed_total{status=\"failed\"} 1.0")
                .doesNotContain("private provider body");
        } finally {
            registry.close();
        }
    }
}
