package com.voltcanary.device.service;

import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.device.domain.Account;
import com.voltcanary.device.dto.DeviceResponse;
import com.voltcanary.device.repository.RegistryQueries;
import com.voltcanary.device.security.AuthenticatedUser;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Reads the devices of the current account. */
@Service
@RequiredArgsConstructor
public class DeviceReads {

    private final RegistryQueries queries;
    private final AccountService accounts;
    private final OwnedDevices owned;
    private final DeviceDescriptions descriptions;

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<DeviceResponse> list(AuthenticatedUser user) {
        return list(user, null, null, null, null, null, null);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<DeviceResponse> list(
        AuthenticatedUser user,
        UUID locationId,
        String type,
        DeviceStatus status,
        String search,
        Integer limit,
        Integer offset
    ) {
        Account account = accounts.currentAccount(user);
        return queries
            .devices(account.getId(), locationId, type, status, search, limit, offset)
            .stream()
            .map(row -> descriptions.describe(row.device(), row.type()))
            .toList();
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public DeviceResponse get(AuthenticatedUser user, UUID id) {
        return descriptions.describe(owned.find(user, id));
    }
}
