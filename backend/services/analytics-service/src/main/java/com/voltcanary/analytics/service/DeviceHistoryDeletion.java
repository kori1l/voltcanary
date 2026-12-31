package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.AnalyticsFailure;
import com.voltcanary.analytics.repository.DeviceHistoryRepository;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.web.DeviceHistoryCleanup;
import com.voltcanary.common.web.JdbcDeviceFence;
import java.util.Collection;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DeviceHistoryDeletion implements DeviceHistoryCleanup {

    private final DeviceHistoryRepository history;
    private final JdbcDeviceFence fence;

    @Transactional
    @Override
    public void purgeSources(Collection<UUID> sources) {
        sources.forEach(history::deleteSource);
    }

    @Transactional
    public boolean writable(UUID device) {
        return fence.writable(device);
    }

    @Transactional
    @Override
    public void close(UUID device, boolean purge) {
        fence.close(device);
        history.cancelOpenJobs(device);
        if (!purge) {
            return;
        }
        if (history.usedByDatasets(device)) {
            throw new ApplicationFailure(
                AnalyticsFailure.DEVICE_HISTORY_IN_USE,
                "Remove dependent ML datasets or feature snapshots before purging device history"
            );
        }
        history.deleteDevice(device);
    }
}
