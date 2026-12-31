package com.voltcanary.aiagent.config;

import com.voltcanary.aiagent.adapter.PrimaryTelemetryHttpReads;
import com.voltcanary.aiagent.service.ConnectionCheck;
import com.voltcanary.aiagent.service.DemoDeviceExecutor;
import com.voltcanary.aiagent.service.IntervalExplanation;
import com.voltcanary.aiagent.service.LatestTelemetryRead;
import com.voltcanary.aiagent.service.LegacyAlertOperations;
import com.voltcanary.aiagent.service.SimulatorTools;
import com.voltcanary.aiagent.service.TelemetryTools;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/** Clients of the owning services that carry out reviewed and read-only actions. */
@Configuration(proxyBeanMethods = false)
class ToolExecutionConfiguration {

    @Bean
    TelemetryTools telemetryTools(
        RestClient.Builder builder,
        AiAgentProperties properties,
        Clock clock
    ) {
        var services = properties.getServices();
        var telemetry = new PrimaryTelemetryHttpReads(
            client(builder, services.getTelemetryBaseUrl())
        );
        return new TelemetryTools(
            telemetry,
            new LatestTelemetryRead(telemetry, clock),
            new ConnectionCheck(client(builder, services.getDeviceBaseUrl()), telemetry, clock),
            new IntervalExplanation(telemetry)
        );
    }

    @Bean
    LegacyAlertOperations legacyAlertOperations(
        RestClient.Builder builder,
        AiAgentProperties properties
    ) {
        return new LegacyAlertOperations(
            client(builder, properties.getServices().getAlertBaseUrl())
        );
    }

    @Bean
    SimulatorTools simulatorTools(RestClient.Builder builder, AiAgentProperties properties) {
        var services = properties.getServices();
        var devices = client(builder, services.getDeviceBaseUrl());
        var simulator = client(builder, services.getSimulatorBaseUrl());
        return new SimulatorTools(devices, simulator, new DemoDeviceExecutor(devices, simulator));
    }

    private static RestClient client(RestClient.Builder builder, String baseUrl) {
        return builder.clone().baseUrl(baseUrl).build();
    }
}
