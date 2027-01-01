package com.voltcanary.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.voltcanary.device.client.DeviceCleanupClient;
import com.voltcanary.device.domain.DeviceDeletionParticipant;
import com.voltcanary.device.domain.DeviceDeletionStatus;
import com.voltcanary.device.repository.DeviceDeletionRepository;
import com.voltcanary.device.service.DeviceDeletionCoordinator;
import com.voltcanary.device.service.DeviceDeletionFinalization;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Queue fairness on the real schema and PostgreSQL clock; participants have already finished. */
@Testcontainers
@Tag("docker")
class DeviceDeletionQueuePostgresTest {

    /** Matches the coordinator page, so the failing rows alone fill one poll. */
    private static final int FAILING_ROWS = 3;
    private static final int HEALTHY_ROWS = 2;
    private static final Duration OLDEST_ROW_AGE = Duration.ofHours(1);
    private static final String FINISHED_PARTICIPANTS = "simulator,hsl,telemetry,analytics,alerts";
    private static final String REGISTRY_ERROR = "Cleanup pending: registry";
    private static final String UNREACHABLE_PARTICIPANT = "http://127.0.0.1:1";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Test
    void rowsWithFailingFinalizationDoNotStarveOtherDeletions() {
        var dataSource = new DriverManagerDataSource(
            POSTGRES.getJdbcUrl(),
            POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
        Flyway.configure()
            .dataSource(dataSource)
            .locations("classpath:db/migration", "classpath:db/platform/postgresql")
            .load()
            .migrate();
        var jdbc = new JdbcTemplate(dataSource);
        Instant oldest = Instant.now().minus(OLDEST_ROW_AGE);
        List<UUID> queued = IntStream.range(0, FAILING_ROWS + HEALTHY_ROWS)
            .mapToObj(position -> enqueue(jdbc, oldest.plusSeconds(position)))
            .toList();
        var failing = queued.subList(0, FAILING_ROWS);
        var healthy = queued.subList(FAILING_ROWS, queued.size());

        var deletions = new DeviceDeletionRepository(jdbc);
        var registry = new DeviceDeletionFinalization(deletions);
        var finalization = mock(DeviceDeletionFinalization.class);
        var blocked = new HashSet<>(failing);
        doAnswer(call -> {
            UUID device = call.getArgument(0);
            if (blocked.contains(device)) {
                throw new DataIntegrityViolationException("blocked");
            }
            registry.complete(device);
            return null;
        })
            .when(finalization)
            .complete(any(UUID.class));
        var coordinator = new DeviceDeletionCoordinator(
            deletions,
            finalization,
            new DeviceCleanupClient(
                "test-internal",
                Arrays.stream(DeviceDeletionParticipant.values()).collect(
                    Collectors.toMap(Function.identity(), participant -> UNREACHABLE_PARTICIPANT)
                )
            )
        );

        coordinator.resume();
        assertThat(queued).allSatisfy(device ->
            assertThat(status(jdbc, device)).isEqualTo(DeviceDeletionStatus.PENDING)
        );
        coordinator.resume();

        assertThat(healthy).allSatisfy(device ->
            assertThat(status(jdbc, device)).isEqualTo(DeviceDeletionStatus.COMPLETED)
        );
        // The failing rows stay visible and keep being retried behind the others.
        assertThat(failing).allSatisfy(device -> {
            assertThat(status(jdbc, device)).isEqualTo(DeviceDeletionStatus.PENDING);
            assertThat(
                jdbc.queryForObject(
                    "select last_error from device_deletions where device_id=?",
                    String.class,
                    device
                )
            ).isEqualTo(REGISTRY_ERROR);
        });
        verify(finalization, times(2)).complete(failing.getFirst());

        blocked.clear();
        coordinator.resume();
        assertThat(queued).allSatisfy(device ->
            assertThat(status(jdbc, device)).isEqualTo(DeviceDeletionStatus.COMPLETED)
        );
    }

    private static UUID enqueue(JdbcTemplate jdbc, Instant updatedAt) {
        UUID device = UUID.randomUUID();
        jdbc.update(
            """
            insert into device_deletions(device_id,account_id,user_id,name,device_type,delete_history,
                source_ids_json,status,completed_steps,created_at,updated_at)
            values(?,?,?,'Queue fixture','FRIDGE',false,'[]',?,?,?,?)
            """,
            device,
            UUID.randomUUID(),
            UUID.randomUUID(),
            DeviceDeletionStatus.PENDING.name(),
            FINISHED_PARTICIPANTS,
            Timestamp.from(updatedAt),
            Timestamp.from(updatedAt)
        );
        return device;
    }

    private static DeviceDeletionStatus status(JdbcTemplate jdbc, UUID device) {
        return DeviceDeletionStatus.valueOf(
            jdbc.queryForObject(
                "select status from device_deletions where device_id=?",
                String.class,
                device
            )
        );
    }
}
