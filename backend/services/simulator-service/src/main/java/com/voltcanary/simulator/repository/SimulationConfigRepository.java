package com.voltcanary.simulator.repository;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.simulator.domain.SimulationConfig;
import com.voltcanary.simulator.domain.SimulationFailure;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SimulationConfigRepository extends JpaRepository<SimulationConfig, UUID> {
    Optional<SimulationConfig> findByDeviceId(UUID deviceId);

    default SimulationConfig required(UUID deviceId) {
        return findByDeviceId(deviceId).orElseThrow(SimulationConfigRepository::notFound);
    }

    static ApplicationFailure notFound() {
        return new ApplicationFailure(
            SimulationFailure.CONFIG_NOT_FOUND,
            "Simulation config not found"
        );
    }
}
