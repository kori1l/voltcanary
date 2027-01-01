package com.voltcanary.device.service;

import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.dto.ReadableResources;
import com.voltcanary.device.metrics.DeviceOperationalMetrics;
import com.voltcanary.device.repository.DeviceRepository;
import com.voltcanary.device.repository.LocationRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Answers for many resources what the reads of one device and one location answer. */
@Service
@RequiredArgsConstructor
public class ReadableResourceQueries {

    /** For each kind of resource; a dashboard definition may name as many. */
    public static final int MAX_RESOURCES_PER_KIND = 500;

    private final AccountService accounts;
    private final DeviceRepository devices;
    private final LocationRepository locations;
    private final DeviceOperationalMetrics metrics;

    public ReadableResources read(AuthenticatedUser user, ReadableResources asked) {
        if (
            asked.deviceIds().size() > MAX_RESOURCES_PER_KIND ||
            asked.locationIds().size() > MAX_RESOURCES_PER_KIND
        ) {
            throw DeviceFailure.READABLE_RESOURCES_TOO_MANY.because(
                "Ask for at most " + MAX_RESOURCES_PER_KIND + " devices and locations"
            );
        }
        UUID account = accounts.currentAccount(user).getId();
        Set<UUID> readableDevices = asked.deviceIds().isEmpty()
            ? Set.of()
            : devices.findIdsInAccount(account, asked.deviceIds());
        for (int i = readableDevices.size(); i < asked.deviceIds().size(); i++) {
            metrics.ownershipRejected();
        }
        Set<UUID> readableLocations = asked.locationIds().isEmpty()
            ? Set.of()
            : locations.findIdsInAccount(account, asked.locationIds());
        return new ReadableResources(readableDevices, readableLocations);
    }
}
