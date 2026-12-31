package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.dto.ActionExecutionResponse;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.nativeops.NativeTableExecutor;
import com.voltcanary.aiagent.vehicle.VehicleMonitoringExecutor;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ToolExecutor {

    private final ActionExecutionBoundary boundary;
    private final DeviceSetupExecutor deviceSetup;
    private final DashboardCreationExecutor dashboardCreation;
    private final NativeTableExecutor nativeTables;
    private final VehicleMonitoringExecutor vehicles;
    private final LegacyAlertOperations legacyAlerts;
    private final SimulatorTools simulators;
    private final TelemetryTools telemetry;

    public ActionExecutionResponse execute(
        AgentAction action,
        String authorization,
        UUID userId,
        Map<String, Object> outputs,
        String idempotencyKey
    ) {
        return boundary.run(
            action,
            outputs,
            () ->
                switch (action.tool()) {
                    case UPDATE_VEHICLE_MONITORING -> vehicles.execute(
                        action,
                        authorization,
                        userId,
                        false
                    );
                    case CREATE_DEVICE -> deviceSetup.execute(
                        action,
                        authorization,
                        idempotencyKey
                    );
                    case CREATE_NATIVE_TABLE -> nativeTables.execute(action, authorization);
                    case APPLY_SOURCE_MAPPING -> nativeTables.executeMapping(
                        action,
                        authorization,
                        false
                    );
                    case CREATE_DASHBOARD, UPDATE_DASHBOARD_DRAFT -> dashboardCreation.execute(
                        action,
                        authorization,
                        idempotencyKey
                    );
                    case CREATE_DATA_SOURCE -> action.parameters().containsKey("provider")
                        ? deviceSetup.connectExisting(action, authorization, idempotencyKey)
                        : simulators.createDataSource(action, authorization, outputs);
                    case CREATE_SIMULATOR_CONFIG -> simulators.createSimulatorConfig(
                        action,
                        authorization,
                        userId,
                        outputs
                    );
                    case VALIDATE_SIMULATOR_YAML -> simulators.validateSimulatorYaml(
                        action,
                        authorization,
                        outputs
                    );
                    case CREATE_ALERT_RULE -> legacyAlerts.createAlertRule(
                        action,
                        authorization,
                        idempotencyKey
                    );
                    case UPDATE_ALERT_RULE -> legacyAlerts.updateAlertRule(action, authorization);
                    case TEST_ALERT_RULE -> legacyAlerts.testAlertRule(action, authorization);
                    case EXPLAIN_ALERT -> legacyAlerts.explainAlert(action, authorization);
                    case OPEN_TELEMETRY_WINDOW -> {
                        telemetry.requireRecordedMetric(action, authorization);
                        yield legacyAlerts.openTelemetryWindow(action);
                    }
                    case READ_LATEST_TELEMETRY -> telemetry.latest(action, authorization);
                    case CHECK_CONNECTION -> telemetry.checkConnection(action, authorization);
                    case EXPLAIN_TELEMETRY_INTERVAL -> telemetry.explainInterval(
                        action,
                        authorization
                    );
                    case CREATE_DEMO_DEVICE -> simulators.createDemoDevice(
                        action,
                        authorization,
                        userId,
                        idempotencyKey
                    );
                    case START_SIMULATION -> simulators.startSimulation(
                        action,
                        authorization,
                        userId,
                        outputs
                    );
                    case STOP_SIMULATION -> simulators.stopSimulation(
                        action,
                        authorization,
                        outputs
                    );
                }
        );
    }

    public ActionExecutionResponse reconcile(
        AgentAction action,
        String authorization,
        Map<String, Object> outputs,
        String key
    ) {
        if (action.tool() == AgentTool.UPDATE_VEHICLE_MONITORING) return boundary.run(
            action,
            outputs,
            () ->
                vehicles.execute(
                    action,
                    authorization,
                    UUID.fromString(action.parameters().get("userId").toString()),
                    true
                )
        );
        if (action.tool() == AgentTool.APPLY_SOURCE_MAPPING) return boundary.run(
            action,
            outputs,
            () -> nativeTables.executeMapping(action, authorization, true)
        );
        return boundary.run(action, outputs, () ->
            action.tool() == AgentTool.CREATE_NATIVE_TABLE
                ? nativeTables.reconcile(action, authorization)
                : dashboardCreation.reconcile(action, authorization, key)
        );
    }

    /** Reads the owner receipt first and creates the row only when no creation was committed. */
    public ActionExecutionResponse resumeDevice(
        AgentAction action,
        String authorization,
        Map<String, Object> outputs,
        String key
    ) {
        return boundary.run(action, outputs, () ->
            deviceSetup
                .receipt(action, authorization, key)
                .orElseGet(() -> deviceSetup.execute(action, authorization, key))
        );
    }

    public ActionExecutionResponse inspectNativeOutcome(
        AgentAction action,
        String authorization,
        Map<String, Object> outputs
    ) {
        return boundary.run(action, outputs, () ->
            nativeTables.inspectOutcome(action, authorization)
        );
    }
}
