package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.common.web.Commercial;
import com.voltcanary.common.web.JacksonRestClients;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;

class DemoDeviceExecutorTest {

    private static final String KEY = "plan:action";
    private static final String AUTHORIZATION = "Bearer fixture";
    private final UUID user = UUID.randomUUID();
    private final UUID device = UUID.randomUUID();
    private final UUID source = UUID.randomUUID();
    private final String configPath = "/simulation/devices/" + device + "/config";
    private final MockRestServiceServer server;
    private final DemoDeviceExecutor executor;

    DemoDeviceExecutorTest() {
        var builder = JacksonRestClients.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        var client = builder.build();
        executor = new DemoDeviceExecutor(client, client);
    }

    @Test
    void createsMarkedDeviceWithItsOwnSimulatorAndStartsIt() {
        expectOwners();
        server.expect(requestTo(configPath)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        server
            .expect(requestTo("/devices/" + device + "/data-sources/" + source + "/token"))
            .andRespond(json("{\"token\":\"fixture-token\"}"));
        server
            .expect(requestTo("/simulation/templates/FRIDGE?sourceId=demo-source"))
            .andRespond(json("{\"yamlConfig\":\"profile: FRIDGE\"}"));
        server
            .expect(requestTo(configPath))
            .andExpect(method(HttpMethod.PUT))
            .andExpect(jsonPath("$.profile").value(DemoTemplate.FRIDGE.name()))
            .andExpect(jsonPath("$.dataSourceId").value(source.toString()))
            .andRespond(json("{}"));
        server
            .expect(requestTo("/simulation/devices/" + device + "/start"))
            .andRespond(json("{\"status\":\"STARTING\"}"));

        var result = execute();

        server.verify();
        assertThat(result)
            .containsEntry("deviceId", device)
            .containsEntry("dataSourceId", source)
            .containsEntry("simulated", true)
            .doesNotContainValue("fixture-token");
    }

    @Test
    void repeatKeepsTheRunningSimulationAndItsToken() {
        expectOwners();
        server
            .expect(requestTo(configPath))
            .andExpect(method(HttpMethod.GET))
            .andRespond(json("{\"dataSourceId\":\"" + source + "\"}"));
        server
            .expect(requestTo("/simulation/devices/" + device + "/start"))
            .andRespond(withStatus(HttpStatus.CONFLICT));
        server
            .expect(requestTo("/simulation/devices/" + device + "/status"))
            .andRespond(json("{\"status\":\"RUNNING\"}"));

        var result = execute();

        server.verify();
        assertThat(result.get("simulationRun")).isEqualTo(Map.of("status", "RUNNING"));
    }

    @Test
    void reviewFixesTheTemplateBeforeApproval() {
        assertThat(
            PrimaryCommandPreparation.demoPayload(Map.of("name", "Demo", "type", "PUMP"))
        )
            .containsEntry("profile", DemoTemplate.PUMP.name())
            .containsEntry("startImmediately", true);
        assertThat(
            PrimaryCommandPreparation.demoPayload(Map.of("name", "Demo", "type", "SMART_PLUG"))
        ).containsEntry("profile", DemoTemplate.GENERIC_APPLIANCE.name());
        assertThatThrownBy(() ->
            PrimaryCommandPreparation.demoPayload(
                Map.of("name", "Demo", "type", "FRIDGE", "profile", "REACTOR")
            )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    private void expectOwners() {
        server
            .expect(requestTo("/devices"))
            .andExpect(header(Commercial.DEMO, "true"))
            .andExpect(header("Idempotency-Key", KEY))
            .andRespond(json("{\"id\":\"" + device + "\"}"));
        server
            .expect(requestTo("/devices/" + device + "/data-sources"))
            .andExpect(header("Idempotency-Key", KEY + "-source"))
            .andExpect(jsonPath("$.sourceType").value("SIMULATOR"))
            .andRespond(json("{\"id\":\"" + source + "\",\"externalId\":\"demo-source\"}"));
    }

    private static org.springframework.test.web.client.ResponseCreator json(String body) {
        return withSuccess(body, MediaType.APPLICATION_JSON);
    }

    private Map<String, Object> execute() {
        var action = new AgentAction(
            UUID.randomUUID(),
            AgentTool.CREATE_DEMO_DEVICE,
            "Demo",
            "",
            true,
            Map.of("name", "Demo", "type", "FRIDGE")
        );
        return executor.execute(action, AUTHORIZATION, user, KEY);
    }
}
