package com.voltcanary.alert.service;

import com.voltcanary.alert.repository.DeviceHistoryRepository;
import com.voltcanary.common.web.DeviceHistoryCleanup;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DeviceHistoryDeletion implements DeviceHistoryCleanup {

    private final DeviceHistoryRepository history;

    @Transactional
    public boolean writable(UUID device) {
        return history.writable(device);
    }

    @Transactional
    @Override
    public void close(UUID device, boolean purge) {
        history.closeFence(device);
        history.disable(device);
        if (purge) {
            history.purge(device);
        }
    }
}
