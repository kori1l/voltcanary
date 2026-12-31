package com.voltcanary.simulator.runner;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import com.voltcanary.common.web.Commercial;
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.simulator.domain.SimulationRun;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class SimulatorUsageTest {

    private static final int MANY_RUNS = 100;

    private final AtomicInteger requests = new AtomicInteger();
    private HttpServer server;
    private SimulatorUsage usage;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(HttpStatus.SERVICE_UNAVAILABLE.value(), -1);
            exchange.close();
        });
        server.start();
        usage = new SimulatorUsage(
            new CommercialClient("http://127.0.0.1:" + server.getAddress().getPort(), "test-token")
        );
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void manyRunsNeedAsManyRequestsAsOneRun() {
        assertThat(usage.refusals(runs(1))).hasSize(1);
        assertThat(requests.getAndSet(0)).isEqualTo(1);

        assertThat(usage.refusals(runs(MANY_RUNS)))
            .hasSize(MANY_RUNS)
            .allSatisfy((run, reason) ->
                assertThat(reason).isEqualTo(Commercial.Reason.UNAVAILABLE)
            );
        assertThat(requests).hasValue(1);
    }

    @Test
    void noRunNeedsNoRequest() {
        assertThat(usage.refusals(List.of())).isEmpty();
        assertThat(requests).hasValue(0);
    }

    private static List<SimulationRun> runs(int count) {
        return IntStream.range(0, count)
            .mapToObj(index -> {
                var run = new SimulationRun();
                run.setId(UUID.randomUUID());
                run.setAccountId(UUID.randomUUID());
                return run;
            })
            .toList();
    }
}
