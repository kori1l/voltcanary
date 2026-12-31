package com.voltcanary.telemetry.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.voltcanary.common.events.telemetry.ObservationClock;
import com.voltcanary.common.events.telemetry.ObservationProvenance;
import com.voltcanary.telemetry.domain.QualityFlag;
import com.voltcanary.telemetry.domain.TelemetryMeasurement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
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
              account_id UUID, device_id UUID NOT NULL, source_id TEXT NOT NULL, recorded_at TIMESTAMP WITH TIME ZONE NOT NULL,
              metric_name TEXT NOT NULL, metric_value DOUBLE PRECISION NOT NULL, unit TEXT, quality TEXT,
              received_at TIMESTAMP WITH TIME ZONE NOT NULL, created_at TIMESTAMP WITH TIME ZONE NOT NULL,
              data_source_id UUID, source_revision BIGINT, observation_clock VARCHAR(16), live_sample BOOLEAN,
              PRIMARY KEY(device_id,source_id,recorded_at,metric_name))
            """
        );
        var repository = new TelemetryMeasurementRepository(jdbc);
        var transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
        UUID account = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        Instant start = Instant.parse("2026-12-04T00:00:00Z");
        var measurements = new ArrayList<TelemetryMeasurement>();
        for (int index = 0; index < SOURCE_ROWS; index++) {
            measurements.add(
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
        }
        int inserted = transaction.execute(status -> repository.insertAll(account, measurements));
        int replay = transaction.execute(status -> repository.insertAll(account, measurements));
        assertEquals(SOURCE_ROWS, inserted);
        assertEquals(0, replay);
        assertEquals(
            SOURCE_ROWS,
            jdbc
                .queryForObject(
                    "SELECT count(*) FROM telemetry.measurements WHERE account_id=?",
                    Integer.class,
                    account
                )
                .intValue()
        );
        repository.insertAll(
            account,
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
                account,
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
        assertEquals(Optional.empty(), repository.latestTimestamp(device, "invented"));
        var series = repository.findSeries(
            device,
            "power",
            start.minusSeconds(1),
            start.plusSeconds(2000)
        );
        assertEquals(EXPECTED_SERIES_LIMIT, series.size());
        assertEquals(start.plusSeconds(EXPECTED_SERIES_LIMIT - 1), series.getLast().recordedAt());
        var times = new ArrayList<Instant>();
        repository.forEachValue(
            device,
            "power",
            start.minusSeconds(1),
            start.plusSeconds(2000),
            (recordedAt, value) -> times.add(recordedAt)
        );
        assertEquals(SOURCE_ROWS, times.size());
        assertEquals(times.stream().sorted().toList(), times);
        verifyFreshness(repository, account, device, start);
    }

    private void verifyFreshness(
        TelemetryMeasurementRepository repository,
        UUID account,
        UUID device,
        Instant start
    ) {
        UUID source = UUID.randomUUID();
        long revision = 1L;
        Instant now = start.plusSeconds(60);
        String metric = "current";
        var live = new ObservationProvenance(source, revision, ObservationClock.SOURCE, false);
        var history = new ObservationProvenance(source, revision, ObservationClock.SOURCE, true);
        Function<Instant, TelemetryMeasurement> reading = at ->
            new TelemetryMeasurement(device, "source", at, metric, 1, "A", QualityFlag.OK, at, at);
        Instant latest = start.plusSeconds(5);
        repository.insertAll(
            account,
            List.of(reading.apply(latest), reading.apply(start), reading.apply(now.plusSeconds(1))),
            live
        );
        assertEquals(0, repository.insertAll(account, List.of(reading.apply(latest)), live));
        repository.insertAll(account, List.of(reading.apply(now)), history);
        repository.insertAll(
            account,
            List.of(reading.apply(now.minusSeconds(1))),
            new ObservationProvenance(source, revision, ObservationClock.RECEIPT, false)
        );
        repository.insertAll(
            account,
            List.of(reading.apply(now.minusSeconds(2))),
            new ObservationProvenance(source, revision, ObservationClock.POLL, false)
        );
        repository.insertAll(
            account,
            List.of(reading.apply(now.minusSeconds(3))),
            new ObservationProvenance(source, revision, ObservationClock.SERVER, false)
        );
        var result = repository.freshness(account, device, source, revision, metric, now);
        assertEquals(latest, result.lastDeviceObservationAt());
        assertEquals(now.minusSeconds(1), result.lastStoredReceiptAt());
        assertEquals(now.minusSeconds(2), result.lastPollAt());
        assertEquals(now.minusSeconds(3), result.lastServerObservationAt());
        var evidence = repository
            .latestLive(account, device, source, revision, metric, now)
            .orElseThrow();
        assertEquals(now.minusSeconds(1), evidence.recordedAt());
        assertEquals(ObservationClock.RECEIPT, evidence.clock());
        assertEquals("A", evidence.unit());
        assertEquals(
            Optional.empty(),
            repository.latestLive(UUID.randomUUID(), device, source, revision, metric, now)
        );
        assertEquals(
            Optional.empty(),
            repository.latestLive(account, device, UUID.randomUUID(), revision, metric, now)
        );
        assertEquals(
            Optional.empty(),
            repository.latestLive(account, device, source, revision + 1, metric, now)
        );
        assertEquals(Optional.of(account), repository.latestAccount(device, now));
        assertEquals(Optional.empty(), repository.latestAccount(UUID.randomUUID(), now));
        assertEquals(
            Optional.of(metric),
            repository.nextSourceMetric(account, device, source, revision, "")
        );
        assertEquals(
            Optional.empty(),
            repository.nextSourceMetric(account, device, source, revision, metric)
        );
        assertEquals(
            Optional.empty(),
            repository.nextSourceMetric(account, device, UUID.randomUUID(), revision, "")
        );
        assertEquals(
            List.of(start),
            repository
                .findInterval(device, metric, start, latest, SOURCE_ROWS)
                .stream()
                .map(TelemetryMeasurement::recordedAt)
                .toList()
        );
        assertEquals(
            null,
            repository
                .freshness(account, device, source, revision + 1, metric, now)
                .lastDeviceObservationAt()
        );
        assertEquals(
            null,
            repository
                .freshness(UUID.randomUUID(), device, source, revision, metric, now)
                .lastStoredReceiptAt()
        );
        assertEquals(
            null,
            repository
                .freshness(account, device, UUID.randomUUID(), revision, metric, now)
                .lastStoredReceiptAt()
        );
    }
}
