package com.voltcanary.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import com.voltcanary.common.business.dashboard.DashboardCadenceSource;
import com.voltcanary.common.business.dashboard.DashboardFreshnessPolicy;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.dashboard.adapter.DashboardBusinessReads;
import com.voltcanary.dashboard.adapter.HttpDashboardEvidenceReads;
import com.voltcanary.dashboard.config.DashboardReadProperties;
import com.voltcanary.dashboard.contract.QueryTypes;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class DashboardScopeFreshnessHttpTest {

    @Test
    void ownerMetadataKeepsWireValuesAndMalformedValuesFailAtActualReadBoundary() throws Exception {
        var mapper = new ObjectMapper().findAndRegisterModules();
        var actor = new DashboardActor(UUID.randomUUID(), UUID.randomUUID());
        var response = mapper
            .createObjectNode()
            .put("userId", actor.userId().toString())
            .put("accountId", actor.accountId().toString())
            .put("requestedCount", 1)
            .put("evaluatedCount", 1);
        var device = response
            .putArray("devices")
            .addObject()
            .put("id", UUID.randomUUID().toString())
            .put("registrationStatus", "OFFLINE")
            .put("cadenceSource", "source_configuration")
            .put("sourcePolicy", "PERIODIC")
            .put("cadenceSeconds", 60);
        var body = new AtomicReference<ObjectNode>(response);
        var server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/internal/dashboard/scope", exchange -> {
            exchange.getRequestBody().readAllBytes();
            var bytes = mapper.writeValueAsBytes(body.get());
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            var uri = URI.create("http://localhost:" + server.getAddress().getPort());
            var adapter = new HttpDashboardEvidenceReads(
                new DashboardReadProperties(
                    uri,
                    uri,
                    uri,
                    uri,
                    "test-service",
                    Duration.ofSeconds(3)
                ),
                mapper,
                new DashboardBusinessReads(mapper, Clock.systemUTC())
            );
            var snapshot = adapter.scope("Bearer test", actor, QueryTypes.Scope.all());
            var actual = snapshot.devices().getFirst();
            assertThat(actual.registrationStatus()).isEqualTo(DeviceStatus.OFFLINE);
            assertThat(actual.cadenceSource()).isEqualTo(
                DashboardCadenceSource.SOURCE_CONFIGURATION
            );
            assertThat(actual.sourcePolicy()).isEqualTo(DashboardFreshnessPolicy.PERIODIC);
            var wire = mapper.valueToTree(actual);
            assertThat(wire.path("registrationStatus").asText()).isEqualTo("OFFLINE");
            assertThat(wire.path("cadenceSource").asText()).isEqualTo("source_configuration");
            assertThat(wire.path("sourcePolicy").asText()).isEqualTo("PERIODIC");

            for (String field : List.of("registrationStatus", "cadenceSource", "sourcePolicy")) {
                for (Object invalid : List.of(0, 1, true, "0", "UNKNOWN", "source", "SINGLE")) {
                    var malformed = response.deepCopy();
                    ((ObjectNode) malformed.path("devices").get(0)).set(
                        field,
                        mapper.valueToTree(invalid)
                    );
                    body.set(malformed);
                    assertThatThrownBy(() ->
                        adapter.scope("Bearer test", actor, QueryTypes.Scope.all())
                    ).isInstanceOfSatisfying(DashboardFailure.class, failure ->
                        assertThat(failure.code()).isEqualTo(
                            DashboardFailureCode.INVALID_READ_RESPONSE
                        )
                    );
                }
            }
            // Query metadata uses the same strict policy boundary, independently of owner responses.
            for (Object invalid : List.of(0, 1, true, "0", "UNKNOWN", "source_configuration")) {
                var query = mapper
                    .createObjectNode()
                    .set("freshnessPolicy", mapper.valueToTree(invalid));
                assertThatThrownBy(() ->
                    mapper.treeToValue(query, QueryTypes.Config.class)
                ).isInstanceOf(JsonMappingException.class);
            }
            // Keep the second canonical owner provenance value distinct from widget overrides.
            device.put("cadenceSource", "dashboard_default").put("sourcePolicy", "MANUAL");
            body.set(response);
            actual = adapter
                .scope("Bearer test", actor, QueryTypes.Scope.all())
                .devices()
                .getFirst();
            assertThat(actual.cadenceSource()).isEqualTo(DashboardCadenceSource.DASHBOARD_DEFAULT);
            assertThat(actual.sourcePolicy()).isEqualTo(DashboardFreshnessPolicy.MANUAL);
        } finally {
            server.stop(0);
        }
    }
}
