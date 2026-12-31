package com.voltcanary.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.voltcanary.analytics.observability.AnalyticsOperationalMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

class AnalyticsOperationalMetricsTest {

    private static final String OLDEST_AGE = "analytics.outbox.oldest.pending.age.seconds";

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @Test
    void anUnreadableDatabaseIsReportedAsUnknownAndNotAsZero() {
        var jdbc = mock(JdbcTemplate.class, ignored -> {
            throw new DataAccessResourceFailureException("database down");
        });
        var metrics = new AnalyticsOperationalMetrics(jdbc, meters);
        assertThat(meters.getMeters()).isNotEmpty();
        assertThat(meters.getMeters()).allSatisfy(meter ->
            assertThat(meters.get(meter.getId().getName()).gauges()).allSatisfy(gauge ->
                assertThat(gauge.value()).isNaN()
            )
        );
        assertThat(metrics).isNotNull();
    }

    @Test
    void anEmptyQueueHasNoAge() {
        var jdbc = mock(JdbcTemplate.class, ignored -> {
            throw new EmptyResultDataAccessException(1);
        });
        var metrics = new AnalyticsOperationalMetrics(jdbc, meters);
        assertThat(meters.get(OLDEST_AGE).gauge().value()).isZero();
        assertThat(metrics).isNotNull();
    }
}
