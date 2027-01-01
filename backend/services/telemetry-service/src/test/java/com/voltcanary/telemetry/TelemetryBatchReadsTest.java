package com.voltcanary.telemetry;

import static com.voltcanary.common.test.SqlStatementCounter.statementsOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.test.SqlStatementCounter;
import com.voltcanary.telemetry.controller.TelemetryBatchController;
import com.voltcanary.telemetry.domain.QualityFlag;
import com.voltcanary.telemetry.domain.TelemetryFailure;
import com.voltcanary.telemetry.domain.TelemetryMeasurement;
import com.voltcanary.telemetry.dto.TelemetryBatchRequests;
import com.voltcanary.telemetry.dto.TelemetryChartResponse;
import com.voltcanary.telemetry.repository.TelemetryMeasurementRepository;
import com.voltcanary.telemetry.service.TelemetryBatchReads;
import com.voltcanary.telemetry.service.TelemetryQueryService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest(
    properties = {
        "spring.datasource.url=jdbc:h2:mem:telemetry-batch-reads-test;DB_CLOSE_DELAY=-1",
        "app.kafka.consume-enabled=false",
        "app.kafka.publish-enabled=false",
        "app.telemetry.authorization.internal-service-token=" + TelemetryBatchReadsTest.TOKEN,
        "app.telemetry.reconciliation.enabled=false",
        "app.telemetry.validation.redis-rate-limit-enabled=false",
        "management.health.redis.enabled=false",
    }
)
@Import(SqlStatementCounter.class)
class TelemetryBatchReadsTest {

    static final String TOKEN = "batch-read-token";
    private static final Instant FROM = Instant.parse("2026-10-01T00:00:00Z");
    private static final Instant TO = FROM.plusSeconds(86_400);

    @Autowired
    TelemetryBatchController controller;

    @Autowired
    TelemetryMeasurementRepository measurements;

    @Autowired
    TelemetryQueryService queries;

    @Test
    void readingsOfManySeriesTakeOneStatementAndEqualTheSingleReads() throws Exception {
        List<TelemetryBatchRequests.Series> series = new ArrayList<>();
        for (int index = 0; index < 20; index++) {
            UUID device = UUID.randomUUID();
            store(device, "gauge.level", index + 1, "source");
            series.add(new TelemetryBatchRequests.Series(device, "gauge.level"));
        }
        series.add(new TelemetryBatchRequests.Series(UUID.randomUUID(), "gauge.level"));
        var one = statementsOf(() -> read(series.subList(0, 1)));
        var many = statementsOf(() -> read(series));
        assertThat(one).hasSize(1);
        assertThat(many).hasSize(1);
        assertThat(read(series)).isEqualTo(
            series
                .stream()
                .map(item -> queries.chart(item.deviceId(), item.metric(), FROM, TO, null))
                .toList()
        );
    }

    @Test
    void denseSeriesKeepsTheLimitOfTheSingleRead() {
        UUID dense = UUID.randomUUID();
        UUID sparse = UUID.randomUUID();
        store(dense, "gauge.level", 1_100, "first");
        store(dense, "gauge.level", 1_100, "second");
        store(sparse, "gauge.level", 3, "first");
        var answers = read(
            List.of(
                new TelemetryBatchRequests.Series(dense, "gauge.level"),
                new TelemetryBatchRequests.Series(sparse, "gauge.level")
            )
        );
        assertThat(answers.getFirst().points()).hasSize(1_000);
        assertThat(answers.getFirst().points().getLast().timestamp()).isEqualTo(
            FROM.plusSeconds(499)
        );
        assertThat(answers.getLast().points()).hasSize(3);
    }

    @Test
    void metricsOfManyDevicesTakeAsManyStatementsAsOneDevice() throws Exception {
        List<UUID> devices = new ArrayList<>();
        for (int index = 0; index < 20; index++) {
            UUID device = UUID.randomUUID();
            store(device, "gauge.level", 2, "source");
            store(device, "gauge.flow" + index, 1, "source");
            store(device, "voltageV", 1, "source");
            devices.add(device);
        }
        devices.add(UUID.randomUUID());
        var one = statementsOf(() -> metrics(devices.subList(0, 1), FROM, TO));
        var many = statementsOf(() -> metrics(devices, FROM, TO));
        assertThat(many).hasSameSizeAs(one).hasSize(2);
        var answers = controller.metrics(
            TOKEN,
            new TelemetryBatchRequests.Metrics(devices, null, null)
        );
        assertThat(answers).hasSameSizeAs(devices);
        for (var answer : answers) {
            assertThat(answer.metrics()).isEqualTo(queries.getMetrics(answer.deviceId()));
        }
        assertThat(answers.getFirst().metrics()).hasSize(3);
        assertThat(answers.getLast().metrics()).isEmpty();
    }

    @Test
    void onlyAnotherServiceMayReadABatch() {
        var devices = List.of(UUID.randomUUID());
        for (String token : new String[] { null, "", "wrong" }) {
            assertFailure(
                () ->
                    controller.metrics(
                        token,
                        new TelemetryBatchRequests.Metrics(devices, null, null)
                    ),
                TelemetryFailure.INTERNAL_TOKEN_REQUIRED
            );
            assertFailure(
                () ->
                    controller.readings(
                        token,
                        new TelemetryBatchRequests.Readings(
                            List.of(
                                new TelemetryBatchRequests.Series(devices.getFirst(), "voltageV")
                            ),
                            FROM,
                            TO
                        )
                    ),
                TelemetryFailure.INTERNAL_TOKEN_REQUIRED
            );
        }
    }

    @Test
    void batchIsBoundedAndKeepsTheRangeLimitOfTheSingleRead() {
        var series = new TelemetryBatchRequests.Series(UUID.randomUUID(), "voltageV");
        assertFailure(() -> read(List.of()), TelemetryFailure.BATCH_READ_INVALID);
        assertFailure(
            () -> read(Collections.nCopies(TelemetryBatchReads.MAX_SERIES + 1, series)),
            TelemetryFailure.BATCH_READ_INVALID
        );
        assertFailure(
            () -> read(List.of(new TelemetryBatchRequests.Series(UUID.randomUUID(), " "))),
            TelemetryFailure.BATCH_READ_INVALID
        );
        assertFailure(
            () ->
                metrics(
                    Collections.nCopies(TelemetryBatchReads.MAX_DEVICES + 1, UUID.randomUUID()),
                    FROM,
                    TO
                ),
            TelemetryFailure.BATCH_READ_INVALID
        );
        assertFailure(
            () -> metrics(List.of(UUID.randomUUID()), FROM, FROM.plusSeconds(86_400L * 31)),
            TelemetryFailure.READ_RANGE_INVALID
        );
    }

    private List<TelemetryChartResponse> read(List<TelemetryBatchRequests.Series> series) {
        return controller.readings(TOKEN, new TelemetryBatchRequests.Readings(series, FROM, TO));
    }

    private void metrics(List<UUID> devices, Instant from, Instant to) {
        controller.metrics(TOKEN, new TelemetryBatchRequests.Metrics(devices, from, to));
    }

    private static void assertFailure(Runnable read, TelemetryFailure expected) {
        assertThatThrownBy(read::run).isInstanceOfSatisfying(ApplicationFailure.class, failure ->
            assertThat(failure.code()).isEqualTo(expected)
        );
    }

    private void store(UUID device, String metric, int count, String source) {
        List<TelemetryMeasurement> values = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            values.add(
                new TelemetryMeasurement(
                    device,
                    source,
                    FROM.plusSeconds(index),
                    metric,
                    index / 3.0,
                    "unit-" + metric,
                    QualityFlag.OK,
                    FROM,
                    FROM
                )
            );
        }
        measurements.insertAll(null, values);
    }
}
