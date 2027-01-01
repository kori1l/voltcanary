package com.voltcanary.telemetry;

import static com.voltcanary.common.test.SqlStatementCounter.statementsOf;
import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.common.test.SqlStatementCounter;
import com.voltcanary.telemetry.domain.PositionTarget;
import com.voltcanary.telemetry.domain.QualityFlag;
import com.voltcanary.telemetry.domain.TelemetryQualityFlag;
import com.voltcanary.telemetry.repository.TelemetryQualityFlagRepository;
import com.voltcanary.telemetry.service.PositionReads;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(
    properties = {
        "spring.datasource.url=jdbc:h2:mem:telemetry-statement-count-test;DB_CLOSE_DELAY=-1",
        "app.kafka.consume-enabled=false",
        "app.kafka.publish-enabled=false",
        "app.telemetry.reconciliation.enabled=false",
        "app.telemetry.validation.redis-rate-limit-enabled=false",
        "management.health.redis.enabled=false",
    }
)
@Import(SqlStatementCounter.class)
class TelemetryStatementCountTest {

    private static final Instant END = Instant.parse("2026-10-11T12:00:00Z");
    private static final int DEVICES = 20;

    @Autowired
    PositionReads positions;

    @Autowired
    TelemetryQualityFlagRepository qualityFlags;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void positionsOfAFleetAreReadTogetherAndEqualTheSingleReads() throws Exception {
        List<PositionTarget> fleet = new ArrayList<>();
        for (int index = 0; index < DEVICES; index++) {
            UUID device = UUID.randomUUID();
            for (int sample = 0; sample <= index % 4; sample++) {
                position(device, "gps", END.minusSeconds(30L * sample));
            }
            position(device, "other", END);
            position(device, "gps", END.plusSeconds(5));
            fleet.add(new PositionTarget(device, "gps"));
        }
        fleet.add(new PositionTarget(UUID.randomUUID(), "gps"));
        assertThat(statementsOf(() -> positions.latest(fleet.subList(0, 1), END))).hasSize(1);
        assertThat(statementsOf(() -> positions.latest(fleet, END))).hasSize(1);
        assertThat(positions.latest(fleet, END)).isEqualTo(
            fleet
                .stream()
                .map(target -> positions.latest(target.deviceId(), target.sourceId(), END))
                .toList()
        );

        Map<UUID, String> sources = fleet
            .stream()
            .collect(Collectors.toMap(PositionTarget::deviceId, PositionTarget::sourceId));
        var from = END.minusSeconds(600);
        assertThat(statementsOf(() -> positions.fleetEvidence(sources, from, END, END))).hasSize(2);
        var evidence = positions.fleetEvidence(sources, from, END, END);
        assertThat(evidence.tracks()).hasSize(fleet.size());
        for (var track : evidence.tracks()) {
            assertThat(track).isEqualTo(positions.history(track.deviceId(), "gps", from, END));
        }
    }

    @Test
    void qualityFlagsOfOneEventAreWrittenTogether() throws Exception {
        UUID reading = UUID.randomUUID();
        jdbc.update(
            """
            insert into telemetry_readings(id,device_id,recorded_at,received_at,metrics_json)
            values (?,?,?,?,'{}')
            """,
            reading,
            UUID.randomUUID(),
            Timestamp.from(END),
            Timestamp.from(END)
        );
        Function<List<QualityFlag>, List<TelemetryQualityFlag>> rows = flags ->
            flags
                .stream()
                .map(flag ->
                    new TelemetryQualityFlag(
                        UUID.randomUUID(),
                        reading,
                        UUID.randomUUID(),
                        flag,
                        "message",
                        END
                    )
                )
                .toList();
        var one = rows.apply(List.of(QualityFlag.DUPLICATE));
        var many = rows.apply(List.of(QualityFlag.values()));
        assertThat(statementsOf(() -> qualityFlags.saveAll(null, one))).hasSize(1);
        assertThat(statementsOf(() -> qualityFlags.saveAll(null, many))).hasSize(1);
        assertThat(statementsOf(() -> qualityFlags.saveAll(null, List.of()))).isEmpty();
        for (var row : many) {
            assertThat(qualityFlags.findByDeviceIdOrderByCreatedAtDesc(row.getDeviceId()))
                .singleElement()
                .satisfies(found -> assertThat(found.getFlag()).isEqualTo(row.getFlag()));
        }
    }

    private void position(UUID device, String source, Instant at) {
        jdbc.update(
            """
            insert into telemetry.positions
            (reading_id,event_id,device_id,source_id,recorded_at,received_at,latitude,longitude,quality)
            values (?,?,?,?,?,?,?,?,?)
            """,
            UUID.randomUUID(),
            UUID.randomUUID(),
            device,
            source,
            Timestamp.from(at),
            Timestamp.from(at),
            44.8,
            20.4,
            QualityFlag.OK.name()
        );
    }
}
