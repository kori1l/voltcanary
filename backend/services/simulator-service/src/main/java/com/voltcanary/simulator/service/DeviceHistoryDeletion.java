package com.voltcanary.simulator.service;

import com.voltcanary.common.web.DeviceHistoryCleanup;
import com.voltcanary.simulator.repository.DeviceHistoryRepository;
import com.voltcanary.simulator.runner.RunningSimulationRegistry;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DeviceHistoryDeletion implements DeviceHistoryCleanup {

    private final DeviceHistoryRepository history;
    private final RunningSimulationRegistry registry;

    @Transactional
    @Override
    public void close(UUID device, boolean purge) {
        history.closeFence(device);
        registry.cancel(device);
        history.disable(device);
        if (purge) {
            history.purge(device);
        }
    }
}
