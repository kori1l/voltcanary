package com.voltcanary.telemetry.service;

import com.voltcanary.common.web.DeviceHistoryCleanup;
import com.voltcanary.common.web.JdbcDeviceFence;
import com.voltcanary.telemetry.repository.DeviceHistoryRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DeviceHistoryDeletion implements DeviceHistoryCleanup {

    private final DeviceHistoryRepository history;
    private final JdbcDeviceFence fence;

    public boolean writable(UUID device) {
        return fence.writable(device);
    }

    @Transactional
    @Override
    public void close(UUID device, boolean purge) {
        fence.close(device);
        if (!purge) {
            return;
        }
        history.delete(device);
    }
}
