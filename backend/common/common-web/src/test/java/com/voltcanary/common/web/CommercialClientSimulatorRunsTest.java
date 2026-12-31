package com.voltcanary.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.voltcanary.common.web.Commercial.Reason;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

class CommercialClientSimulatorRunsTest {

    private static final String AVAILABLE = """
    {"account":"%s","operation":"%s","permit":{"decision":{"reason":"AVAILABLE","meter":"SIMULATOR",
    "remaining":1},"phase":"RESERVED","deadline":"2030-01-01T00:00:00Z","replay":true}}""";
    private static final String EXHAUSTED_ALLOWANCE = """
    {"account":"%s","operation":"%s","permit":{"decision":{"reason":"EXHAUSTED",
    "meter":"SIMULATOR","remaining":0}}}""";

    private final ObjectMapper json = new ObjectMapper();
    private final List<JsonNode> requests = new CopyOnWriteArrayList<>();
    private Function<JsonNode, String> answer = run -> fill(AVAILABLE, run);
    private HttpStatus status = HttpStatus.OK;
    private HttpServer server;
    private CommercialClient client;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            var body = json.readTree(exchange.getRequestBody());
            requests.add(body);
            var items = new ArrayList<String>();
            body.path("runs").forEach(run -> items.add(answer.apply(run)));
            byte[] bytes = ("[" + String.join(",", items) + "]").getBytes();
            exchange.getResponseHeaders().add("Content-Type", MediaType.APPLICATION_JSON_VALUE);
            exchange.sendResponseHeaders(status.value(), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        client = new CommercialClient(
            "http://127.0.0.1:" + server.getAddress().getPort(),
            "test-token"
        );
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void oneRequestAnswersManyRunsAndLargeSetsArePaged() {
        assertThat(client.reserveSimulatorRuns(runs(1))).hasSize(1);
        assertThat(requests).hasSize(1);
        requests.clear();
        var decisions = client.reserveSimulatorRuns(runs(100));
        assertThat(requests).hasSize(1);
        assertThat(decisions).hasSize(100);
        assertThat(decisions.values()).allMatch(Commercial.Decision::allowed);
        requests.clear();
        assertThat(client.reserveSimulatorRuns(runs(101))).hasSize(101);
        assertThat(requests).hasSize(2);
    }

    @Test
    void aRefusalBelongsToItsOwnRun() {
        var runs = runs(2);
        var refused = runs.getFirst().operation();
        answer = run ->
            fill(
                run.path("operation").asText().equals(refused.toString())
                    ? EXHAUSTED_ALLOWANCE
                    : AVAILABLE,
                run
            );
        var decisions = client.reserveSimulatorRuns(runs);
        assertThat(decisions.get(refused).allowed()).isFalse();
        assertThat(decisions.get(runs.getLast().operation()).allowed()).isTrue();
    }

    @Test
    void aMissingOrFailedAnswerIsNeverAnApproval() {
        var run = runs(1);
        var id = run.getFirst().operation();
        answer = ignored -> "null";
        assertThat(client.reserveSimulatorRuns(run).get(id).reason()).isEqualTo(Reason.UNAVAILABLE);
        status = HttpStatus.SERVICE_UNAVAILABLE;
        answer = ignored -> fill(AVAILABLE, ignored);
        assertThat(client.reserveSimulatorRuns(run).get(id).reason()).isEqualTo(Reason.UNAVAILABLE);
    }

    private static List<CommercialClient.SimulatorRun> runs(int count) {
        return IntStream.range(0, count)
            .mapToObj(i -> new CommercialClient.SimulatorRun(UUID.randomUUID(), UUID.randomUUID()))
            .toList();
    }

    private static String fill(String template, JsonNode run) {
        return template.formatted(run.path("account").asText(), run.path("operation").asText());
    }
}
