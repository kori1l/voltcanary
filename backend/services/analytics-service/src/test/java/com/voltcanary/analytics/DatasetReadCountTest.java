package com.voltcanary.analytics;

import static com.voltcanary.common.test.SqlStatementCounter.statementsOf;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.analytics.config.AnalyticsDownstreamProperties;
import com.voltcanary.analytics.domain.MlModelFamily;
import com.voltcanary.analytics.domain.MlTrainingSplitStrategy;
import com.voltcanary.analytics.dto.MlDatasetLabelReadinessDto;
import com.voltcanary.analytics.dto.MlDatasetWorkbenchPreviewRequest;
import com.voltcanary.analytics.dto.MlMetricSelectionMode;
import com.voltcanary.analytics.service.MlDatasetLabelReadinessService;
import com.voltcanary.analytics.service.MlDatasetMetricCoverage;
import com.voltcanary.analytics.service.MlDatasetSupportService;
import com.voltcanary.analytics.service.MlDatasetTelemetryRow;
import com.voltcanary.analytics.service.MlDatasetTimeline;
import com.voltcanary.analytics.service.MlDatasetValidationResult;
import com.voltcanary.analytics.telemetry.TelemetryClient;
import com.voltcanary.analytics.telemetry.TelemetrySeries;
import com.voltcanary.common.test.SqlStatementCounter;
import com.voltcanary.common.web.JacksonRestClients;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.http.client.MockClientHttpResponse;

/** The number of devices and metrics of a dataset does not change the number of reads. */
@SpringBootTest(
    properties = {
        "app.kafka.consume-enabled=false",
        "app.kafka.publish-enabled=false",
        "app.analytics.authorization.enabled=false",
        "app.analytics.outbox.reconciliation.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:dataset-read-count;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=false",
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=true",
    }
)
@Import(SqlStatementCounter.class)
class DatasetReadCountTest {

    private static final int DEVICES = 20;
    private static final int MIN_SAMPLES = 1;
    private static final long MAX_GAP_SECONDS = 3_600;
    private static final int HORIZON_DAYS = 7;
    private static final Instant FROM = Instant.parse("2026-07-01T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-07-02T00:00:00Z");

    @Autowired
    MlDatasetTimeline timeline;

    @Autowired
    MlDatasetLabelReadinessService readiness;

    @Autowired
    MlDatasetSupportService support;

    @Autowired
    JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();
    private final List<String> requests = new ArrayList<>();

    @Test
    void metricCoverageNeedsOneRequestForMetricsAndOneForReadings() {
        var coverage = new MlDatasetMetricCoverage(client(), support);
        for (int devices : List.of(1, DEVICES)) {
            requests.clear();
            var metrics = coverage.availableMetrics(
                devices(devices),
                FROM,
                TO,
                MlMetricSelectionMode.COMMON,
                MIN_SAMPLES,
                MAX_GAP_SECONDS
            );
            assertThat(metrics).hasSize(2);
            assertThat(requests).containsExactly(
                "POST /internal/telemetry/metrics",
                "POST /internal/telemetry/readings"
            );
        }
    }

    @Test
    void moreSeriesThanOneRequestAllowsAreDividedIntoFullRequests() {
        var client = client();
        var device = UUID.randomUUID();
        var series = IntStream.rangeClosed(0, TelemetryClient.MAX_SERIES_PER_REQUEST)
            .mapToObj(index -> new TelemetrySeries(device, "metric" + index))
            .toList();
        var answers = client.readings(series, FROM, TO);
        assertThat(answers.keySet()).containsExactlyInAnyOrderElementsOf(series);
        assertThat(requests).hasSize(2);
        requests.clear();
        assertThat(client.readings(List.of(), FROM, TO)).isEmpty();
        assertThat(requests).isEmpty();
    }

    @Test
    void maintenanceWindowsOfAllDevicesAreReadWithOneStatement() throws Exception {
        var account = UUID.randomUUID();
        var devices = devices(DEVICES);
        for (UUID device : devices) {
            maintenance(account, device);
        }
        var one = devices.subList(0, 1);
        int single = statementsOf(() ->
            timeline.timeline(account, preview(one), validation(one))
        ).size();
        assertThat(
            statementsOf(() -> timeline.timeline(account, preview(devices), validation(devices)))
        ).hasSize(single);
        assertThat(timeline.timeline(account, preview(devices), validation(devices)))
            .flatExtracting(bucket -> bucket.events())
            .isNotEmpty();

        int singleReadiness = statementsOf(() -> labels(account, one)).size();
        assertThat(statementsOf(() -> labels(account, devices))).hasSize(singleReadiness);
        // Every sample is inside the maintenance window of its own device.
        assertThat(labels(account, devices).maintenanceExcludedLabels()).isEqualTo(DEVICES);
    }

    private MlDatasetLabelReadinessDto labels(UUID account, List<UUID> devices) {
        return readiness.labelReadiness(
            account,
            MlModelFamily.FAILURE_PREDICTION,
            HORIZON_DAYS,
            FROM,
            TO,
            validation(devices)
        );
    }

    private TelemetryClient client() {
        var builder = JacksonRestClients.builder().requestInterceptor((request, body, next) -> {
            requests.add(request.getMethod() + " " + request.getURI().getPath());
            return answer(json.readTree(body));
        });
        return new TelemetryClient(
            builder,
            new AnalyticsDownstreamProperties(),
            InternalPropertiesFixture.internalProperties(),
            new SimpleMeterRegistry()
        );
    }

    /** Telemetry with two metrics on every device and one sample in every requested series. */
    private ClientHttpResponse answer(JsonNode request) {
        var answer = json.createArrayNode();
        for (JsonNode device : request.path("deviceIds")) {
            var metrics = answer
                .addObject()
                .put("deviceId", device.textValue())
                .putArray("metrics");
            for (String name : List.of("activePowerW", "voltageV")) {
                metrics.addObject().put("name", name).put("type", "number");
            }
        }
        for (JsonNode series : request.path("series")) {
            answer
                .addObject()
                .put("deviceId", series.path("deviceId").textValue())
                .put("metric", series.path("metric").textValue())
                .putArray("points")
                .addObject()
                .put("timestamp", FROM.toString())
                .put("value", 1);
        }
        var response = new MockClientHttpResponse(
            answer.toString().getBytes(StandardCharsets.UTF_8),
            HttpStatus.OK
        );
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        return response;
    }

    private void maintenance(UUID account, UUID device) {
        jdbc.update(
            """
            insert into maintenance_windows_read_model
            (maintenance_window_id,account_id,device_id,title,start_at,end_at,suppress_alerts,
             exclude_from_analytics,exclude_from_ml,version,updated_at)
            values (?,?,?,'Service',?,?,true,true,true,1,?)
            """,
            UUID.randomUUID(),
            account,
            device,
            Timestamp.from(FROM),
            Timestamp.from(TO),
            Timestamp.from(FROM)
        );
    }

    private static List<UUID> devices(int count) {
        return Stream.generate(UUID::randomUUID).limit(count).toList();
    }

    private static MlDatasetValidationResult validation(List<UUID> devices) {
        var rows = devices
            .stream()
            .map(device ->
                new MlDatasetTelemetryRow(
                    device,
                    "activePowerW",
                    "activePowerW",
                    "W",
                    "W",
                    FROM.plusSeconds(60),
                    1
                )
            )
            .toList();
        return new MlDatasetValidationResult(
            true,
            rows.size(),
            0,
            0,
            List.of(),
            Map.of(),
            Map.of(),
            Map.of(),
            Map.of(),
            rows
        );
    }

    private static MlDatasetWorkbenchPreviewRequest preview(List<UUID> devices) {
        return new MlDatasetWorkbenchPreviewRequest(
            MlModelFamily.FAILURE_PREDICTION,
            devices,
            null,
            null,
            MlMetricSelectionMode.COMMON,
            List.of("activePowerW"),
            FROM,
            TO,
            null,
            HORIZON_DAYS,
            MlTrainingSplitStrategy.TIME_BASED,
            null,
            null,
            MIN_SAMPLES,
            MAX_GAP_SECONDS,
            1
        );
    }
}
