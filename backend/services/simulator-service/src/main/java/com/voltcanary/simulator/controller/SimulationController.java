package com.voltcanary.simulator.controller;

import com.voltcanary.common.web.PageResponse;
import com.voltcanary.simulator.domain.SimulationProfile;
import com.voltcanary.simulator.dto.SaveSimulationConfigRequest;
import com.voltcanary.simulator.dto.SimulationConfigResponse;
import com.voltcanary.simulator.dto.SimulationConfigVersionResponse;
import com.voltcanary.simulator.dto.SimulationPresetResponse;
import com.voltcanary.simulator.dto.SimulationRunDetailResponse;
import com.voltcanary.simulator.dto.SimulationRunResponse;
import com.voltcanary.simulator.dto.ValidateConfigRequest;
import com.voltcanary.simulator.dto.ValidateConfigResponse;
import com.voltcanary.simulator.runner.SimulationRunManager;
import com.voltcanary.simulator.runner.SimulationRunQueries;
import com.voltcanary.simulator.service.SimulationProfileService;
import jakarta.validation.Valid;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/simulation")
@RequiredArgsConstructor
public class SimulationController {

    private static final int FIRST_PAGE_INDEX = 0;

    private static final String DEFAULT_PROFILE = "FRIDGE";
    private static final String DEFAULT_SOURCE_ID = "sim-fridge-001";
    private static final String DEFAULT_PRESET = "NORMAL_OPERATION";

    private static final int DEFAULT_RUN_PAGE_SIZE = 25;

    private final SimulationProfileService profileService;
    private final SimulationRunManager runManager;
    private final SimulationRunQueries runQueries;

    @GetMapping("/devices/{deviceId}/config")
    public SimulationConfigResponse getConfig(@PathVariable("deviceId") UUID deviceId) {
        return profileService.get(deviceId);
    }

    @PutMapping("/devices/{deviceId}/config")
    public SimulationConfigResponse saveConfig(
        @RequestHeader("X-User-Id") UUID userId,
        @PathVariable("deviceId") UUID deviceId,
        @Valid @RequestBody SaveSimulationConfigRequest request
    ) {
        return profileService.save(userId, deviceId, request);
    }

    @PostMapping("/devices/{deviceId}/config/validate")
    public ValidateConfigResponse validateConfig(
        @PathVariable("deviceId") UUID deviceId,
        @Valid @RequestBody ValidateConfigRequest request
    ) {
        return profileService.validate(request.yamlConfig());
    }

    @PostMapping("/devices/{deviceId}/config/reset-template")
    public Map<String, String> resetTemplate(
        @PathVariable("deviceId") UUID deviceId,
        @RequestParam(value = "profile", defaultValue = DEFAULT_PROFILE) SimulationProfile profile,
        @RequestParam(value = "sourceId", defaultValue = DEFAULT_SOURCE_ID) String sourceId,
        @RequestParam(value = "preset", defaultValue = DEFAULT_PRESET) String preset
    ) {
        return Map.of("yamlConfig", profileService.template(profile, sourceId, preset));
    }

    @GetMapping("/devices/{deviceId}/config/versions")
    public List<SimulationConfigVersionResponse> configVersions(
        @PathVariable("deviceId") UUID deviceId
    ) {
        return profileService.versions(deviceId);
    }

    @GetMapping("/templates")
    public List<String> templates() {
        return Arrays.stream(SimulationProfile.values()).map(Enum::name).toList();
    }

    @GetMapping("/presets")
    public List<SimulationPresetResponse> presets() {
        return profileService.presets();
    }

    @GetMapping("/templates/{profile}")
    public Map<String, String> template(
        @PathVariable("profile") SimulationProfile profile,
        @RequestParam(value = "sourceId", defaultValue = DEFAULT_SOURCE_ID) String sourceId,
        @RequestParam(value = "preset", defaultValue = DEFAULT_PRESET) String preset
    ) {
        return Map.of("yamlConfig", profileService.template(profile, sourceId, preset));
    }

    @PostMapping("/devices/{deviceId}/start")
    public SimulationRunResponse start(
        @RequestHeader("X-User-Id") UUID userId,
        @PathVariable("deviceId") UUID deviceId
    ) {
        return runManager.start(userId, deviceId);
    }

    @PostMapping("/devices/{deviceId}/stop")
    public SimulationRunResponse stop(@PathVariable("deviceId") UUID deviceId) {
        return runManager.stop(deviceId, "Stopped by user");
    }

    @GetMapping("/devices/{deviceId}/status")
    public SimulationRunResponse status(@PathVariable("deviceId") UUID deviceId) {
        return runQueries.status(deviceId);
    }

    @GetMapping("/devices/{deviceId}/runs")
    public PageResponse<SimulationRunResponse> runs(
        @PathVariable("deviceId") UUID deviceId,
        @RequestParam(value = "page", defaultValue = "" + FIRST_PAGE_INDEX) int page,
        @RequestParam(value = "size", defaultValue = "" + DEFAULT_RUN_PAGE_SIZE) int size
    ) {
        return runQueries.runs(deviceId, page, size);
    }

    @GetMapping("/runs/{runId}")
    public SimulationRunDetailResponse run(@PathVariable("runId") UUID runId) {
        return runQueries.run(runId);
    }
}
