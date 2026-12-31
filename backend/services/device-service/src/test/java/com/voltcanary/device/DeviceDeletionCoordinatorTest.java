package com.voltcanary.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpServer;
import com.voltcanary.device.client.DeviceCleanupClient;
import com.voltcanary.device.domain.DeviceDeletionParticipant;
import com.voltcanary.device.repository.DeviceDeletionRepository;
import com.voltcanary.device.service.DeviceDeletionCoordinator;
import com.voltcanary.device.service.DeviceDeletionFinalization;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class DeviceDeletionCoordinatorTest {

    private static final int DELETIONS_PER_RUN = 3;
    private static final int OLDEST_AGE_MINUTES = 10;

    @Test
    void failingFinalDeletionsDoNotBlockTheNextOne() {
        JdbcTemplate jdbc = new JdbcTemplate(
            new DriverManagerDataSource(
                "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1",
                "sa",
                ""
            )
        );
        jdbc.execute(
            "create table device_deletions(device_id uuid primary key,completed_steps varchar(255),source_ids_json text,status varchar(30),last_error varchar(255),created_at timestamp,updated_at timestamp)"
        );
        var devices = new ArrayList<UUID>();
        for (int position = 0; position <= DELETIONS_PER_RUN; position++) {
            devices.add(UUID.randomUUID());
            jdbc.update(
                "insert into device_deletions values(?,'simulator,hsl,telemetry,analytics,alerts','[]','PENDING',null,CURRENT_TIMESTAMP,dateadd('MINUTE',?,CURRENT_TIMESTAMP))",
                devices.get(position),
                position - OLDEST_AGE_MINUTES
            );
        }
        UUID healthy = devices.getLast();
        var finalization = mock(DeviceDeletionFinalization.class);
        doThrow(new IllegalStateException("registry down"))
            .when(finalization)
            .complete(argThat(device -> !healthy.equals(device)));
        String unused = "http://127.0.0.1:1";
        var coordinator = new DeviceDeletionCoordinator(
            new DeviceDeletionRepository(jdbc),
            finalization,
            cleanup(List.of(unused, unused, unused, unused, unused))
        );
        coordinator.resume();
        verify(finalization, never()).complete(healthy);
        coordinator.resume();
        verify(finalization, times(1)).complete(healthy);
    }

    @Test
    void retriesUnavailableParticipantWithoutRepeatingCompletedCleanup() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate(
            new DriverManagerDataSource(
                "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1",
                "sa",
                ""
            )
        );
        jdbc.execute(
            "create table device_deletions(device_id uuid primary key,completed_steps varchar(255),source_ids_json text,status varchar(30),last_error varchar(255),created_at timestamp,updated_at timestamp)"
        );
        UUID device = UUID.randomUUID();
        jdbc.update(
            "insert into device_deletions values(?,'','[\"hsl-bus-test\"]','PENDING',null,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",
            device
        );
        AtomicBoolean available = new AtomicBoolean(false);
        var servers = new ArrayList<HttpServer>();
        var calls = new ArrayList<AtomicInteger>();
        var urls = new ArrayList<String>();
        try {
            for (int i = 0; i < 5; i++) {
                int participant = i;
                var count = new AtomicInteger();
                calls.add(count);
                HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
                server.createContext("/internal/device-deletions/", exchange -> {
                    count.incrementAndGet();
                    assertThat(
                        exchange.getRequestHeaders().getFirst("X-Internal-Service-Token")
                    ).isEqualTo("test-internal");
                    exchange.sendResponseHeaders(
                        participant == 0 && !available.get() ? 503 : 200,
                        -1
                    );
                    exchange.close();
                });
                server.start();
                servers.add(server);
                urls.add("http://127.0.0.1:" + server.getAddress().getPort());
            }
            var finalization = mock(DeviceDeletionFinalization.class);
            var coordinator = new DeviceDeletionCoordinator(
                new DeviceDeletionRepository(jdbc),
                finalization,
                cleanup(urls)
            );
            coordinator.resume();
            verify(finalization, never()).complete(device);
            assertThat(
                jdbc.queryForObject("select status from device_deletions", String.class)
            ).isEqualTo("PENDING");
            available.set(true);
            coordinator.resume();
            verify(finalization, times(1)).complete(device);
            assertThat(calls.get(0).get()).isEqualTo(2);
            for (int i = 1; i < 5; i++) {
                assertThat(calls.get(i).get()).isEqualTo(1);
            }
        } finally {
            servers.forEach(server -> server.stop(0));
        }
    }

    @Test
    void namesDependentModelsAsTheReasonOnlyForAnalytics() {
        UUID device = UUID.randomUUID();
        assertThat(lastError(device, DeviceDeletionParticipant.ANALYTICS)).startsWith(
            "Cleanup blocked: dependent ML datasets"
        );
        assertThat(lastError(device, DeviceDeletionParticipant.ALERTS)).isEqualTo(
            "Cleanup pending: alerts"
        );
    }

    private static String lastError(UUID device, DeviceDeletionParticipant conflicting) {
        var deletions = mock(DeviceDeletionRepository.class);
        when(deletions.oldestUnfinished(DELETIONS_PER_RUN)).thenReturn(
            List.of(
                new DeviceDeletionRepository.Unfinished(
                    device,
                    EnumSet.complementOf(EnumSet.of(conflicting)),
                    false
                )
            )
        );
        var cleanup = mock(DeviceCleanupClient.class);
        when(cleanup.request(conflicting, device)).thenReturn(DeviceCleanupClient.Answer.CONFLICT);
        new DeviceDeletionCoordinator(
            deletions,
            mock(DeviceDeletionFinalization.class),
            cleanup
        ).resume();
        var error = ArgumentCaptor.forClass(String.class);
        verify(deletions).postpone(eq(device), error.capture());
        return error.getValue();
    }

    /** URLs in the order telemetry, analytics, alerts, simulator, HSL. */
    private static DeviceCleanupClient cleanup(List<String> urls) {
        return new DeviceCleanupClient(
            "test-internal",
            Map.of(
                DeviceDeletionParticipant.TELEMETRY,
                urls.get(0),
                DeviceDeletionParticipant.ANALYTICS,
                urls.get(1),
                DeviceDeletionParticipant.ALERTS,
                urls.get(2),
                DeviceDeletionParticipant.SIMULATOR,
                urls.get(3),
                DeviceDeletionParticipant.HSL,
                urls.get(4)
            )
        );
    }
}
