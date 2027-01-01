package com.voltcanary.simulator.service;

import com.voltcanary.simulator.domain.SimulationConfig;
import com.voltcanary.simulator.domain.SimulationConfigVersion;
import com.voltcanary.simulator.dto.SimulationConfigVersionResponse;
import com.voltcanary.simulator.repository.SimulationConfigVersionRepository;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class SimulationProfileVersionWriter {

    private final SimulationConfigVersionRepository versionRepository;
    private final SimulationProfileMapper mapper;
    private final Clock clock;

    public void save(SimulationConfig config, UUID userId) {
        SimulationConfigVersion version = new SimulationConfigVersion();
        version.setId(UUID.randomUUID());
        version.setConfigId(config.getId());
        version.setVersion(config.getYamlVersion());
        version.setYamlConfig(config.getYamlConfig());
        version.setCreatedAt(clock.instant());
        version.setCreatedBy(userId);
        versionRepository.save(version);
    }

    public List<SimulationConfigVersionResponse> versions(UUID configId) {
        return versionRepository
            .findByConfigIdOrderByVersionDesc(configId)
            .stream()
            .map(mapper::toVersionResponse)
            .toList();
    }
}
