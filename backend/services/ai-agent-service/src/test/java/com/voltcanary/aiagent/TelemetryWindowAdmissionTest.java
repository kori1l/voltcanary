package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.voltcanary.aiagent.config.AiAgentProperties;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.service.ActionExecutionBoundary;
import com.voltcanary.aiagent.service.ToolExecutor;
import com.voltcanary.common.web.JacksonRestClients;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;

class TelemetryWindowAdmissionTest {

    private final UUID device = UUID.randomUUID();
    private final org.springframework.web.client.RestClient.Builder builder =
        JacksonRestClients.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

    private ToolExecutor executor() {
        var properties = new AiAgentProperties();
        properties.getServices().setTelemetryBaseUrl("http://telemetry");
        return new ToolExecutor(builder, properties, null, new ActionExecutionBoundary(), null);
    }

    private AgentAction action(String metric) {
        return new AgentAction(
            UUID.randomUUID(),
            AgentTool.OPEN_TELEMETRY_WINDOW,
            "Open telemetry",
            "Read only",
            false,
            Map.of("deviceId", device.toString(), "metric", metric)
        );
    }

    @Test
    void registeredLatestReadUsesTheExactOwnerQueryAndReturnsMeasuredEvidence() {
        var observed = java.time.Instant.now().minusSeconds(3600);
        server
            .expect(requestTo("http://telemetry/telemetry/devices/" + device + "/metrics"))
            .andRespond(
                withSuccess(
                    "[{\"name\":\"activePowerW\",\"unit\":\"W\"}]",
                    MediaType.APPLICATION_JSON
                )
            );
        server
            .expect(
                requestTo(
                    "http://telemetry/telemetry/devices/" + device + "/latest?metric=activePowerW"
                )
            )
            .andExpect(header("Authorization", "Bearer owner"))
            .andRespond(
                withSuccess(
                    "{\"deviceId\":\"" +
                        device +
                        "\",\"timestamp\":\"" +
                        observed +
                        "\",\"readings\":{\"activePowerW\":0.0}}",
                    MediaType.APPLICATION_JSON
                )
            );
        var read = new AgentAction(
            UUID.randomUUID(),
            AgentTool.READ_LATEST_TELEMETRY,
            "Read latest",
            "Read only",
            false,
            Map.of("deviceId", device.toString(), "metric", "activePowerW")
        );
        var result = executor().execute(
            read,
            "Bearer owner",
            UUID.randomUUID(),
            new HashMap<>(),
            "read"
        );
        assertThat(result.status()).isEqualTo(ActionExecutionStatus.SUCCESS);
        assertThat(result.result().get("latestTelemetry")).isInstanceOfSatisfying(
            com.voltcanary.aiagent.domain.LatestTelemetryEvidence.class,
            evidence -> {
                assertThat(evidence.value()).isEqualTo(0.0);
                assertThat(evidence.observedAt()).isEqualTo(observed);
                assertThat(evidence.freshness()).isEqualTo(
                    com.voltcanary.aiagent.domain.LatestTelemetryEvidence.Freshness.STALE
                );
            }
        );
        server.verify();
    }

    @Test
    void inventedEnumNameDoesNotProduceSuccessfulEmptyTelemetryRoute() {
        server
            .expect(requestTo("http://telemetry/telemetry/devices/" + device + "/metrics"))
            .andExpect(header("Authorization", "Bearer owner"))
            .andRespond(
                withSuccess(
                    "[{\"name\":\"activePowerW\",\"unit\":\"W\"}]",
                    MediaType.APPLICATION_JSON
                )
            );
        var result = executor().execute(
            action("ACTIVE_POWER"),
            "Bearer owner",
            UUID.randomUUID(),
            new HashMap<>(),
            "read"
        );
        assertThat(result.status()).isEqualTo(ActionExecutionStatus.FAILED);
        assertThat(result.result()).doesNotContainKey("route");
        server.verify();
    }

    @Test
    void actualCustomMetricRemainsExactInsteadOfBeingLimitedToABuiltinEnum() {
        server
            .expect(requestTo("http://telemetry/telemetry/devices/" + device + "/metrics"))
            .andRespond(
                withSuccess(
                    "[{\"name\":\"custom.load\",\"unit\":\"W\"}]",
                    MediaType.APPLICATION_JSON
                )
            );
        var result = executor().execute(
            action("custom.load"),
            "Bearer owner",
            UUID.randomUUID(),
            new HashMap<>(),
            "read"
        );
        assertThat(result.status()).isEqualTo(ActionExecutionStatus.SUCCESS);
        assertThat(result.result().get("route")).isEqualTo(
            "/devices/" + device + "?tab=telemetry&metric=custom.load"
        );
        server.verify();
    }

    @Test
    void currentOwnerDenialCannotReturnARecordedNavigationSuccess() {
        server
            .expect(requestTo("http://telemetry/telemetry/devices/" + device + "/metrics"))
            .andRespond(withStatus(HttpStatus.FORBIDDEN));
        var result = executor().execute(
            action("activePowerW"),
            "Bearer owner",
            UUID.randomUUID(),
            new HashMap<>(),
            "read"
        );
        assertThat(result.status()).isEqualTo(ActionExecutionStatus.FAILED);
        assertThat(result.result()).doesNotContainKey("route");
        server.verify();
    }
}
