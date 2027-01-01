package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.adapter.HslDeviceIntegration;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import com.voltcanary.common.web.JacksonRestClients;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;

class SharedRestClientBuilderTest {

    private static final String AUTHORIZATION = "Bearer owner";

    @Test
    void clientsOfOneBuilderKeepTheirOwnAddressesAndLeaveTheBuilderUnchanged() {
        var properties = new AiAgentProperties();
        properties.getServices().setDeviceBaseUrl("http://devices");
        properties.getServices().setAlertBaseUrl("http://alerts");
        properties.getServices().setDashboardBaseUrl("http://dashboards");
        properties.getServices().setHslConnectorBaseUrl("http://hsl");
        var builder = JacksonRestClients.builder().baseUrl("http://shared");
        var server = MockRestServiceServer.bindTo(builder).build();
        var hsl = new HslDeviceIntegration(builder, properties);
        var setup = new DeviceSetupExecutor(builder, properties, List.of(hsl));
        var contexts = new AuthorizedPlanningContext(
            properties,
            builder,
            new PlanningInputGuard(),
            List.of(hsl),
            new ObjectMapper()
        );
        String device = UUID.randomUUID().toString();
        server
            .expect(requestTo("http://devices/devices?search=Pump&limit=100"))
            .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server
            .expect(requestTo("http://devices/devices"))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withSuccess("{\"id\":\"" + device + "\"}", MediaType.APPLICATION_JSON));
        server
            .expect(requestTo("http://hsl/bindings/" + device))
            .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        server
            .expect(requestTo("http://shared/probe"))
            .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertThat(contexts.hasDeviceName("Pump", AUTHORIZATION)).isFalse();
        setup.execute(
            new AgentAction(
                UUID.randomUUID(),
                AgentTool.CREATE_DEVICE,
                "create",
                "create",
                true,
                Map.of("name", "Pump", "type", "PUMP")
            ),
            AUTHORIZATION,
            "stable-key"
        );
        hsl.status(device, AUTHORIZATION);
        builder.build().get().uri("/probe").retrieve().toBodilessEntity();

        server.verify();
    }
}
