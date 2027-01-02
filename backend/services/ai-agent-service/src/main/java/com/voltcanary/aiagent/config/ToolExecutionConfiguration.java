package com.voltcanary.aiagent.config;

import com.voltcanary.aiagent.adapter.AlertDestinationHttpReads;
import com.voltcanary.aiagent.adapter.AlertHttpReads;
import com.voltcanary.aiagent.adapter.PrimaryDeviceHttpReads;
import com.voltcanary.aiagent.adapter.PrimaryTelemetryHttpReads;
import com.voltcanary.aiagent.service.AlertActions;
import com.voltcanary.aiagent.service.AlertAnswers;
import com.voltcanary.aiagent.service.AlertExplanation;
import com.voltcanary.aiagent.service.AlertTools;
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
    AlertTools alertTools(RestClient.Builder builder, AiAgentProperties properties, Clock clock) {
        var services = properties.getServices();
        var owner = client(builder, services.getAlertBaseUrl());
        var alerts = new AlertHttpReads(owner);
        var destinations = new AlertDestinationHttpReads(owner);
        var devices = new PrimaryDeviceHttpReads(client(builder, services.getDeviceBaseUrl()));
        var telemetry = new PrimaryTelemetryHttpReads(
            client(builder, services.getTelemetryBaseUrl())
        );
        return new AlertTools(
            new LegacyAlertOperations(owner),
            new AlertActions(owner, alerts),
            new AlertAnswers(alerts, destinations, devices, clock),
            new AlertExplanation(alerts, destinations, devices, telemetry)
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
