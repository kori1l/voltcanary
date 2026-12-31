package com.voltcanary.common.web;

import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class DeviceHistoryDeletionController {

    private final DeviceHistoryCleanup history;
    private final DeviceDeletionAuthorization authorization;

    public DeviceHistoryDeletionController(
        DeviceHistoryCleanup history,
        DeviceDeletionAuthorization authorization
    ) {
        this.history = history;
        this.authorization = authorization;
    }

    @PostMapping("/internal/device-deletions/{deviceId}")
    public Map<String, DeviceDeletionAuthorization.CleanupStatus> remove(
        @PathVariable("deviceId") UUID deviceId,
        @RequestHeader(value = InternalServiceToken.HEADER, required = false) String token
    ) {
        var deletion = authorization.requireDeletion(deviceId, token);
        history.close(deviceId, false);
        if (deletion.purge()) {
            history.close(deviceId, true);
            history.purgeSources(deletion.sourceIds());
        }
        return Map.of("status", DeviceDeletionAuthorization.CleanupStatus.COMPLETED);
    }
}
