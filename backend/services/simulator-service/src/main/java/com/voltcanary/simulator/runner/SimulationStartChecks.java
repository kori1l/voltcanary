package com.voltcanary.simulator.runner;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.simulator.client.VehicleSimulationTarget;
import com.voltcanary.simulator.domain.SimulationConfig;
import com.voltcanary.simulator.domain.SimulationConfigStatus;
import com.voltcanary.simulator.domain.SimulationFailure;
import com.voltcanary.simulator.domain.SimulationProtocol;
import com.voltcanary.simulator.domain.SimulationRun;
import com.voltcanary.simulator.repository.DeviceHistoryRepository;
import com.voltcanary.simulator.repository.SimulationConfigRepository;
import com.voltcanary.simulator.repository.SimulationRunRepository;
import com.voltcanary.simulator.yaml.SimulationConfigModel;
import com.voltcanary.simulator.yaml.SimulationYamlParser;
import com.voltcanary.simulator.yaml.SimulationYamlValidator;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Decides whether a device can start a simulation. */
@Component
@RequiredArgsConstructor
class SimulationStartChecks {

    record Startable(SimulationConfig config, SimulationConfigModel model) {}

    private final TransactionTemplate simulationTransactions;
    private final SimulationConfigRepository configs;
    private final SimulationRunRepository runs;
    private final DeviceHistoryRepository history;
    private final SimulationYamlParser parser;
    private final SimulationYamlValidator validator;
    private final VehicleSimulationTarget target;

    /** Calls the device service, so it must not run in a transaction. */
    Startable startable(UUID userId, UUID deviceId) {
        SimulationConfig config = simulationTransactions.execute(status -> validConfig(deviceId));
        SimulationConfigModel model = parser.parse(config.getYamlConfig());
        target.require(userId, deviceId, config.getDataSourceId(), model);
        if (
            model.protocol() == SimulationProtocol.HTTP &&
            (config.getSourceToken() == null || config.getSourceToken().isBlank())
        ) {
            throw new ApplicationFailure(
                SimulationFailure.SOURCE_TOKEN_MISSING,
                "Simulation source token is missing"
            );
        }
        return new Startable(config, model);
    }

    UUID account(UUID deviceId) {
        return target.account(deviceId);
    }

    void requireWritable(UUID deviceId) {
        if (!history.writable(deviceId)) {
            throw new ApplicationFailure(SimulationFailure.DEVICE_DELETED, "Device deleted");
        }
    }

    void requireNoActiveRun(UUID deviceId) {
        if (
            runs
                .findFirstByDeviceIdAndActiveKeyOrderByStartedAtDesc(
                    deviceId,
                    SimulationRun.ACTIVE_KEY
                )
                .isPresent()
        ) {
            throw new ApplicationFailure(
                SimulationFailure.ALREADY_RUNNING,
                "Simulation is already running"
            );
        }
    }

    private SimulationConfig validConfig(UUID deviceId) {
        requireWritable(deviceId);
        SimulationConfig config = configs.required(deviceId);
        if (
            config.getStatus() == SimulationConfigStatus.INVALID ||
            !validator.validate(config.getYamlConfig()).isEmpty()
        ) {
            throw new ApplicationFailure(
                SimulationFailure.CONFIG_INVALID,
                "Simulation config is invalid"
            );
        }
        return config;
    }
}
