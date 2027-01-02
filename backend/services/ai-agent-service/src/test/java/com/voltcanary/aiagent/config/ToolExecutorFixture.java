package com.voltcanary.aiagent.config;

import static org.mockito.Mockito.mock;

import com.voltcanary.aiagent.nativeops.NativeTableExecutor;
import com.voltcanary.aiagent.service.ActionExecutionBoundary;
import com.voltcanary.aiagent.service.DashboardCreationExecutor;
import com.voltcanary.aiagent.service.DeviceSetupExecutor;
import com.voltcanary.aiagent.service.ToolExecutor;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import com.voltcanary.aiagent.vehicle.VehicleMonitoringExecutor;
import java.time.Clock;
import org.springframework.web.client.RestClient;

/** The executor with the clients of the real configuration; native tables and vehicles are mocks. */
public final class ToolExecutorFixture {

    private ToolExecutorFixture() {}

    public static ToolExecutor executor(
        RestClient.Builder builder,
        AiAgentProperties properties,
        DeviceSetupExecutor deviceSetup
    ) {
        var configuration = new ToolExecutionConfiguration();
        return new ToolExecutor(
            new ActionExecutionBoundary(),
            deviceSetup,
            mock(DashboardCreationExecutor.class),
            mock(NativeTableExecutor.class),
            mock(VehicleMonitoringExecutor.class),
            configuration.alertTools(builder, properties, Clock.systemUTC()),
            configuration.simulatorTools(builder, properties),
            configuration.telemetryTools(builder, properties, Clock.systemUTC())
        );
    }
}
