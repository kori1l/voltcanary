package com.voltcanary.device.service;

import com.voltcanary.device.domain.InvalidRequestException;
import com.voltcanary.device.exception.NotFoundException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.repository.AccountRowRepository;
import com.voltcanary.device.repository.LocationTreeRepository;
import java.util.HashSet;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Serializes hierarchy writes per account and reads fresh ancestor pointers. */
@Service
@RequiredArgsConstructor
public class LocationHierarchy {

    private final AccountRowRepository accounts;
    private final LocationTreeRepository locations;

    @Transactional(propagation = Propagation.MANDATORY)
    public void validate(UUID account, UUID location, UUID proposedParent) {
        accounts.lock(account);
        var visited = new HashSet<UUID>();
        UUID cursor = proposedParent;
        while (cursor != null) {
            if (cursor.equals(location) || !visited.add(cursor)) {
                throw new InvalidRequestException(DeviceMessages.LOCATION_HIERARCHY_CYCLE);
            }
            cursor = locations
                .find(account, cursor)
                .orElseThrow(() -> new NotFoundException(DeviceMessages.PARENT_LOCATION_NOT_FOUND))
                .parent();
        }
    }
}
