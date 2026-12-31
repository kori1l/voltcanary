package com.voltcanary.simulator.service;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.simulator.client.VehicleSimulationTarget;
import com.voltcanary.simulator.domain.SimulationConfig;
import com.voltcanary.simulator.domain.SimulationConfigStatus;
import com.voltcanary.simulator.domain.SimulationFailure;
import com.voltcanary.simulator.domain.SimulationProfile;
import com.voltcanary.simulator.dto.SaveSimulationConfigRequest;
import com.voltcanary.simulator.dto.SimulationConfigResponse;
import com.voltcanary.simulator.dto.SimulationConfigVersionResponse;
import com.voltcanary.simulator.dto.SimulationPresetResponse;
import com.voltcanary.simulator.dto.ValidateConfigResponse;
import com.voltcanary.simulator.dto.ValidationError;
import com.voltcanary.simulator.repository.SimulationConfigRepository;
import com.voltcanary.simulator.yaml.SimulationTemplates;
import com.voltcanary.simulator.yaml.SimulationYamlParser;
import com.voltcanary.simulator.yaml.SimulationYamlValidator;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SimulationProfileService {

    private final SimulationConfigRepository configRepository;
    private final SimulationProfileVersionWriter versionWriter;
    private final SimulationProfileMapper mapper;
    private final SimulationYamlValidator validator;
    private final SimulationTemplates templates;
    private final VehicleSimulationTarget target;
    private final SimulationYamlParser parser;
    private final Clock clock;

    @Transactional(readOnly = true)
    public SimulationConfigResponse get(UUID deviceId) {
        return mapper.toResponse(configRepository.required(deviceId));
    }

    @Transactional
    public SimulationConfigResponse save(
        UUID userId,
        UUID deviceId,
        SaveSimulationConfigRequest request
    ) {
        List<ValidationError> errors = validator.validate(request.yamlConfig());
        if (errors.isEmpty()) {
            var model = parser.parse(request.yamlConfig());
            if (model.profile() != request.profile() || model.protocol() != request.protocol()) {
                throw new ApplicationFailure(
                    SimulationFailure.CONFIG_DOES_NOT_MATCH_YAML,
                    "Profile/protocol must match YAML"
                );
            }
            target.require(userId, deviceId, request.dataSourceId(), model);
        }
        Instant now = clock.instant();
        SimulationConfig config = configRepository.findByDeviceId(deviceId).orElseGet(() -> {
            SimulationConfig created = new SimulationConfig();
            created.setId(UUID.randomUUID());
            created.setDeviceId(deviceId);
            created.setCreatedAt(now);
            created.setCreatedBy(userId);
            created.setYamlVersion(0);
            return created;
        });
        config.setAccountId(target.account(deviceId));
        if (!request.dataSourceId().equals(config.getDataSourceId())) {
            config.setSourceToken(null);
        }
        config.setDataSourceId(request.dataSourceId());
        config.setName(request.name());
        config.setProfile(request.profile());
        config.setProtocol(request.protocol());
        config.setYamlConfig(request.yamlConfig());
        config.setYamlVersion(config.getYamlVersion() + 1);
        config.setStatus(
            errors.isEmpty() ? SimulationConfigStatus.ACTIVE : SimulationConfigStatus.INVALID
        );
        if (request.sourceToken() != null && !request.sourceToken().isBlank()) {
            config.setSourceToken(request.sourceToken());
        }
        config.setUpdatedAt(now);
        config.setUpdatedBy(userId);
        SimulationConfig saved = configRepository.save(config);
        versionWriter.save(saved, userId);
        return mapper.toResponse(saved);
    }

    public ValidateConfigResponse validate(String yaml) {
        List<ValidationError> errors = validator.validate(yaml);
        return new ValidateConfigResponse(errors.isEmpty(), errors);
    }

    public String template(SimulationProfile profile, String sourceId) {
        return templates.template(profile, sourceId);
    }

    public String template(SimulationProfile profile, String sourceId, String preset) {
        return templates.template(profile, sourceId, preset);
    }

    public List<SimulationPresetResponse> presets() {
        return templates.presets();
    }

    @Transactional(readOnly = true)
    public List<SimulationConfigVersionResponse> versions(UUID deviceId) {
        SimulationConfig config = configRepository.required(deviceId);
        return versionWriter.versions(config.getId());
    }
}
