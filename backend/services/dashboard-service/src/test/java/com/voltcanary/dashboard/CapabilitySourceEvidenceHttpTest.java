package com.voltcanary.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.voltcanary.dashboard.adapter.HttpDashboardCapabilityEvidence;
import com.voltcanary.dashboard.config.DashboardReadProperties;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.port.TemplateDeviceCatalogue;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class CapabilitySourceEvidenceHttpTest {

    @Test
    void actualOwnerReadsKeepKnownAndUnknownStatesAndRejectMalformedMetadata() throws Exception {
        var mapper = new ObjectMapper();
        UUID device = UUID.randomUUID(),
            source = UUID.randomUUID();
        var latest = new AtomicReference<>("{}");
        var fields = new AtomicReference<>("[]");
        var server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/telemetry/devices/" + device + "/fields", exchange -> {
            byte[] bytes = fields.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.createContext("/telemetry/devices/" + device + "/positions/latest", exchange -> {
            byte[] bytes = latest.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            var uri = URI.create("http://localhost:" + server.getAddress().getPort());
            TemplateDeviceCatalogue catalogue = (authorization, id) -> {
                assertThat(authorization).isEqualTo("Bearer test");
                assertThat(id).isEqualTo(device);
                return new TemplateDeviceCatalogue.Device(
                    device,
                    "Vehicle",
                    "VEHICLE",
                    List.of(),
                    List.of(new TemplateDeviceCatalogue.Source(source, "gps"))
                );
            };
            var adapter = new HttpDashboardCapabilityEvidence(
                catalogue,
                new DashboardReadProperties(
                    uri,
                    uri,
                    uri,
                    uri,
                    "test-service",
                    Duration.ofSeconds(3)
                )
            );
            for (String wire : List.of("FRESH", "STALE", "NO_DATA", "UNKNOWN")) {
                latest.set("{\"freshness\":\"" + wire + "\"}");
                var read = adapter.read("Bearer test", device);
                assertThat(
                    mapper.valueToTree(read.sources().getFirst()).path("freshness").asText()
                ).isEqualTo(wire);
            }
            for (String absent : List.of("{}", "{\"freshness\":null}")) {
                latest.set(absent);
                assertThat(
                    adapter.read("Bearer test", device).sources().getFirst().freshness().name()
                ).isEqualTo("UNKNOWN");
            }
            for (String invalid : List.of(
                "0",
                "1",
                "true",
                "[]",
                "{}",
                "\"0\"",
                "\"OBSERVED\"",
                "\"fresh\""
            )) {
                latest.set("{\"freshness\":" + invalid + "}");
                assertThatThrownBy(() ->
                    adapter.read("Bearer test", device)
                ).isInstanceOfSatisfying(DashboardFailure.class, failure ->
                    assertThat(failure.code()).isEqualTo(DashboardFailureCode.INVALID_READ_RESPONSE)
                );
            }
            latest.set("[]");
            assertThatThrownBy(() -> adapter.read("Bearer test", device)).isInstanceOf(
                DashboardFailure.class
            );
            latest.set("{}");
            var records = mapper.createArrayNode();
            for (int i = 0; i < 400; i++) {
                records
                    .addObject()
                    .put("key", "field" + i)
                    .put("type", "number");
            }
            fields.set(records.toString());
            assertThat(adapter.read("Bearer test", device).fields()).hasSize(400);
            records.addObject().put("key", "extra").put("type", "number");
            fields.set(records.toString());
            assertThatThrownBy(() -> adapter.read("Bearer test", device)).isInstanceOfSatisfying(
                DashboardFailure.class,
                failure -> assertThat(failure.code()).isEqualTo(DashboardFailureCode.LIMIT_EXCEEDED)
            );
            fields.set("[{\"key\":false,\"type\":\"number\"}]");
            assertThatThrownBy(() -> adapter.read("Bearer test", device)).isInstanceOf(
                DashboardFailure.class
            );
            for (String type : List.of("decimal", "point", "spatial_ref", "instant")) {
                fields.set(
                    mapper
                        .createArrayNode()
                        .add(mapper.createObjectNode().put("key", "typed").put("type", type))
                        .toString()
                );
                assertThatThrownBy(() ->
                    adapter.read("Bearer test", device)
                ).isInstanceOfSatisfying(DashboardFailure.class, failure ->
                    assertThat(failure.code()).isEqualTo(DashboardFailureCode.INVALID_READ_RESPONSE)
                );
            }
        } finally {
            server.stop(0);
        }
    }
}
