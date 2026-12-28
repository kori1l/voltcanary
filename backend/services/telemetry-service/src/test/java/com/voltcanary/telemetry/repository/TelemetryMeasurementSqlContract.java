package com.voltcanary.telemetry.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.voltcanary.telemetry.domain.QualityFlag;
import com.voltcanary.telemetry.domain.TelemetryMeasurement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Real adapter SQL on both database profiles; this minimal fixture does not qualify Timescale migrations. */
abstract class TelemetryMeasurementSqlContract {

    private static final int EXPECTED_SERIES_LIMIT = 1000;
    private static final int SOURCE_ROWS = EXPECTED_SERIES_LIMIT + 1;

    abstract DataSource source();

    @Test
    void duplicateBatchesLatestReadsAndSeriesLimitRetainTheirContracts() {
        var source = source();
        var jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE SCHEMA telemetry");
        jdbc.execute(
            """
            CREATE TABLE telemetry.measurements (
              device_id UUID NOT NULL, source_id TEXT NOT NULL, recorded_at TIMESTAMP WITH TIME ZONE NOT NULL,
              metric_name TEXT NOT NULL, metric_value DOUBLE PRECISION NOT NULL, unit TEXT, quality TEXT,
              received_at TIMESTAMP WITH TIME ZONE NOT NULL, created_at TIMESTAMP WITH TIME ZONE NOT NULL,
              PRIMARY KEY(device_id,source_id,recorded_at,metric_name))
            """
        );
        var repository = new TelemetryMeasurementRepository(jdbc);
        var transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
        UUID device = UUID.randomUUID();
        Instant start = Instant.parse("2026-12-04T00:00:00Z");
        var measurements = new ArrayList<TelemetryMeasurement>();
        for (int index = 0; index < SOURCE_ROWS; index++) measurements.add(
            new TelemetryMeasurement(
                device,
                "source",
                start.plusSeconds(index),
                "power",
                index,
                "W",
                QualityFlag.OK,
                start,
                start
            )
        );
        int inserted = transaction.execute(status -> repository.insertAll(measurements));
        int replay = transaction.execute(status -> repository.insertAll(measurements));
        assertEquals(SOURCE_ROWS, inserted);
        assertEquals(0, replay);
        repository.insertAll(
            List.of(
                new TelemetryMeasurement(
                    UUID.randomUUID(),
                    "source",
                    start.plusSeconds(2000),
                    "power",
                    1,
                    "V",
                    QualityFlag.OK,
                    start,
                    start
                )
            )
        );
        assertEquals("W", repository.findUnit(device, "power"));
        assertEquals("", repository.findUnit(device, "missing"));
        assertEquals(
            start.plusSeconds(SOURCE_ROWS - 1),
            repository.latestTimestamp(device).orElseThrow()
        );
        transaction.executeWithoutResult(ignored ->
            repository.insertAll(
                List.of(
                    new TelemetryMeasurement(
                        device,
                        "source",
                        start.plusSeconds(SOURCE_ROWS + 10),
                        "voltage",
                        230,
                        "V",
                        QualityFlag.OK,
                        start,
                        start
                    )
                )
            )
        );
        assertEquals(
            start.plusSeconds(SOURCE_ROWS + 10),
            repository.latestTimestamp(device).orElseThrow()
        );
        assertEquals(
            start.plusSeconds(SOURCE_ROWS - 1),
            repository.latestTimestamp(device, "power").orElseThrow()
        );
        assertEquals(
            start.plusSeconds(SOURCE_ROWS + 10),
            repository.latestTimestamp(device, "voltage").orElseThrow()
        );
        assertEquals(java.util.Optional.empty(), repository.latestTimestamp(device, "invented"));
        var series = repository.findSeries(
            device,
            "power",
            start.minusSeconds(1),
            start.plusSeconds(2000)
        );
        assertEquals(EXPECTED_SERIES_LIMIT, series.size());
        assertEquals(start.plusSeconds(EXPECTED_SERIES_LIMIT - 1), series.getLast().recordedAt());
        assertEquals(
            SOURCE_ROWS,
            repository
                .findSeriesRaw(device, "power", start.minusSeconds(1), start.plusSeconds(2000))
                .size()
        );
    }
}
