package com.voltcanary.simulator.runner;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.web.PageResponse;
import com.voltcanary.simulator.domain.SimulationConfig;
import com.voltcanary.simulator.domain.SimulationFailure;
import com.voltcanary.simulator.domain.SimulationRun;
import com.voltcanary.simulator.domain.SimulationRunStatus;
import com.voltcanary.simulator.dto.SimulationRunDetailResponse;
import com.voltcanary.simulator.dto.SimulationRunEventResponse;
import com.voltcanary.simulator.dto.SimulationRunResponse;
import com.voltcanary.simulator.repository.SimulationConfigRepository;
import com.voltcanary.simulator.repository.SimulationRunEventRepository;
import com.voltcanary.simulator.repository.SimulationRunRepository;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads the state and the history of simulation runs. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SimulationRunQueries {

    private static final int MAX_PAGE_SIZE = 100;

    private final SimulationConfigRepository configs;
    private final SimulationRunRepository runs;
    private final SimulationRunEventRepository events;
    private final RunningSimulationRegistry registry;
    private final Clock clock;

    public SimulationRunResponse status(UUID deviceId) {
        SimulationConfig config = configs.required(deviceId);
        return runs
            .findFirstByDeviceIdOrderByStartedAtDesc(deviceId)
            .map(run ->
                registry.isRunning(deviceId) || run.getStatus() != SimulationRunStatus.RUNNING
                    ? SimulationRunResponse.of(run, config)
                    : staleStopped(run, config)
            )
            .orElse(
                new SimulationRunResponse(
                    null,
                    SimulationRunStatus.STOPPED,
                    config.getProfile().name(),
                    config.getProtocol(),
                    0,
                    null,
                    null,
                    null
                )
            );
    }

    public PageResponse<SimulationRunResponse> runs(UUID deviceId, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new ApplicationFailure(
                SimulationFailure.RUN_PAGE_INVALID,
                "page must be non-negative and size must be between 1 and " + MAX_PAGE_SIZE
            );
        }
        SimulationConfig config = configs.required(deviceId);
        var found = runs.findByDeviceId(
            deviceId,
            PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "startedAt", "id"))
        );
        var content = found
            .stream()
            .map(run -> SimulationRunResponse.of(run, config))
            .toList();
        return new PageResponse<>(
            content,
            page,
            size,
            found.getTotalElements(),
            found.getTotalPages()
        );
    }

    public SimulationRunDetailResponse run(UUID runId) {
        SimulationRun run = runs
            .findById(runId)
            .orElseThrow(() ->
                new ApplicationFailure(SimulationFailure.RUN_NOT_FOUND, "Simulation run not found")
            );
        SimulationConfig config = configs
            .findById(run.getConfigId())
            .orElseThrow(SimulationConfigRepository::notFound);
        List<SimulationRunEventResponse> history = events
            .findByRunIdOrderByCreatedAtAsc(runId)
            .stream()
            .map(event ->
                new SimulationRunEventResponse(
                    event.getId(),
                    event.getEventType(),
                    event.getMessage(),
                    event.getCreatedAt()
                )
            )
            .toList();
        return new SimulationRunDetailResponse(SimulationRunResponse.of(run, config), history);
    }

    private SimulationRunResponse staleStopped(SimulationRun run, SimulationConfig config) {
        return new SimulationRunResponse(
            run.getId(),
            SimulationRunStatus.STOPPED,
            config.getProfile().name(),
            config.getProtocol(),
            run.getGeneratedPoints(),
            run.getStartedAt(),
            run.getStoppedAt() == null ? clock.instant() : run.getStoppedAt(),
            "Stopped because simulator-service is not running this job in memory."
        );
    }
}
