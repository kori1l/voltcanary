package com.voltcanary.device.service;

import com.voltcanary.device.repository.DeviceDeletionRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DeviceDeletionFinalization {

    private final DeviceDeletionRepository deletions;

    @Transactional
    public void complete(UUID device) {
        if (deletions.lockForCompletion(device)) {
            deletions.purgeRegistry(device);
        }
        deletions.complete(device);
    }
}
