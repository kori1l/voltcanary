package com.voltcanary.alert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.voltcanary.alert.observability.AlertOperationalMetrics;
import com.voltcanary.alert.observability.OperationalCountRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class AlertOperationalMetricsTest {

    private static final String OLDEST_AGE = "alert.notifications.oldest.pending.age.seconds";

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @Test
    void anUnreadableDatabaseIsReportedAsUnknownAndNotAsZero() {
        var jdbc = mock(JdbcTemplate.class, ignored -> {
            throw new DataAccessResourceFailureException("database down");
        });
        var metrics = metrics(jdbc);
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
        var metrics = metrics(jdbc);
        assertThat(meters.get(OLDEST_AGE).gauge().value()).isZero();
        assertThat(metrics).isNotNull();
    }

    @Test
    void everyGaugeReadsTheMigratedSchema() {
        var source = new DriverManagerDataSource(
            "jdbc:h2:mem:alert-metrics;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=false",
            "sa",
            ""
        );
        Flyway.configure().dataSource(source).load().migrate();
        var metrics = metrics(new JdbcTemplate(source));
        assertThat(meters.getMeters()).isNotEmpty();
        assertThat(meters.getMeters()).allSatisfy(meter ->
            assertThat(meters.get(meter.getId().getName()).gauges()).allSatisfy(gauge ->
                assertThat(gauge.value()).as(meter.getId().getName()).isZero()
            )
        );
        assertThat(metrics).isNotNull();
    }

    private AlertOperationalMetrics metrics(JdbcTemplate jdbc) {
        return new AlertOperationalMetrics(
            new OperationalCountRepository(jdbc),
            Clock.systemUTC(),
            meters
        );
    }
}
