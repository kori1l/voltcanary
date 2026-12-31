package com.voltcanary.common.web;

import static com.voltcanary.common.web.Commercial.ROOT;

import com.voltcanary.common.web.Commercial.Decision;
import com.voltcanary.common.web.Commercial.DemoState;
import com.voltcanary.common.web.Commercial.Meter;
import com.voltcanary.common.web.Commercial.Permit;
import com.voltcanary.common.web.Commercial.Reason;
import com.voltcanary.common.web.Commercial.Recovery;
import com.voltcanary.common.web.Commercial.Request;
import com.voltcanary.common.web.Commercial.Retention;
import com.voltcanary.common.web.Commercial.Settlement;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Service-only authority. A missing or invalid response is never an approval. */
public class CommercialClient {

    private static final Duration TIMEOUT = Duration.ofSeconds(4);
    private static final int MAX_SIMULATOR_RUNS_PER_REQUEST = 100;

    private final RestClient client;

    public CommercialClient(
        @Value("${DEVICE_SERVICE_URI:http://localhost:8082}") String base,
        @Value("${INTERNAL_SERVICE_TOKEN}") String token
    ) {
        var factory = new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(TIMEOUT).build()
        );
        factory.setReadTimeout(TIMEOUT);
        client = JacksonRestClients.builder()
            .requestFactory(factory)
            .baseUrl(base + ROOT)
            .defaultHeader("X-Internal-Service-Token", token)
            .build();
    }

    public Permit require(Request request) {
        try {
            var permit = client.post().uri("/reserve").body(request).retrieve().body(Permit.class);
            if (permit == null || permit.decision() == null || permit.decision().reason() == null) {
                throw unavailable(request.meter());
            }
            if (!permit.decision().allowed()) {
                throw new UsageDenied(permit.decision());
            }
            if (permit.phase() == null || permit.deadline() == null) {
                throw unavailable(request.meter());
            }
            return permit;
        } catch (HttpClientErrorException error) {
            if (error.getStatusCode() == HttpStatus.CONFLICT) {
                throw conflict(request.meter());
            }
            throw unavailable(request.meter());
        } catch (RestClientException error) {
            throw unavailable(request.meter());
        }
    }

    public record SimulatorRun(UUID account, UUID operation) {}

    public record SimulatorRuns(List<SimulatorRun> runs) {}

    public record SimulatorPermit(UUID account, UUID operation, Permit permit) {}

    /**
     * Checks many simulator runs with few requests. Every run gets a decision: without a readable
     * answer it is {@link Reason#UNAVAILABLE}, never an approval.
     */
    public Map<UUID, Decision> reserveSimulatorRuns(List<SimulatorRun> runs) {
        Map<UUID, Decision> decisions = new LinkedHashMap<>();
        for (SimulatorRun run : runs) {
            decisions.put(run.operation(), unavailable(Meter.SIMULATOR).decision());
        }
        var remaining = new ArrayList<>(runs);
        while (!remaining.isEmpty()) {
            var page = remaining.subList(
                0,
                Math.min(MAX_SIMULATOR_RUNS_PER_REQUEST, remaining.size())
            );
            for (SimulatorPermit answer : simulatorPermits(List.copyOf(page))) {
                decisions.computeIfPresent(answer.operation(), (run, missing) ->
                    valid(answer.permit()) ? answer.permit().decision() : missing
                );
            }
            page.clear();
        }
        return decisions;
    }

    private List<SimulatorPermit> simulatorPermits(List<SimulatorRun> page) {
        try {
            var answer = client
                .post()
                .uri("/simulator-runs/reserve")
                .body(new SimulatorRuns(page))
                .retrieve()
                .body(SimulatorPermit[].class);
            return answer == null
                ? List.of()
                : Arrays.stream(answer)
                      .filter(Objects::nonNull)
                      .filter(permit -> permit.operation() != null)
                      .toList();
        } catch (RestClientException error) {
            return List.of();
        }
    }

    private static boolean valid(Permit permit) {
        return (
            permit != null &&
            permit.decision() != null &&
            permit.decision().reason() != null &&
            (!permit.decision().allowed() || (permit.phase() != null && permit.deadline() != null))
        );
    }

    public Retention[] retention() {
        return client.get().uri("/retention").retrieve().body(Retention[].class);
    }

    /** An unreadable answer is a failure, never proof that the device is real. */
    public boolean demonstration(UUID account, UUID device) {
        try {
            var state = client
                .get()
                .uri("/accounts/{account}/devices/{device}/demo", account, device)
                .retrieve()
                .body(DemoState.class);
            if (state == null) {
                throw unavailable(null);
            }
            return state.temporary();
        } catch (RestClientException error) {
            throw unavailable(null);
        }
    }

    public void settle(Settlement result) {
        try {
            client.post().uri("/settle").body(result).retrieve().toBodilessEntity();
        } catch (RestClientException error) {
            throw unavailable(null);
        }
    }

    public static UsageDenied conflict(Meter meter) {
        return new UsageDenied(new Decision(Reason.CONFLICT, Recovery.RELOAD, meter, 0, null));
    }

    private static UsageDenied unavailable(Meter meter) {
        return new UsageDenied(
            new Decision(Reason.UNAVAILABLE, Recovery.RETRY_LATER, meter, 0, null)
        );
    }
}
