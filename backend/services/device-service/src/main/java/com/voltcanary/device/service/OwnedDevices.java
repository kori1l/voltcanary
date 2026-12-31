package com.voltcanary.device.service;

import com.voltcanary.device.domain.Account;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.exception.NotFoundException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.metrics.DeviceOperationalMetrics;
import com.voltcanary.device.repository.DeviceRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Finds a device only for the account of the caller. */
@Service
@RequiredArgsConstructor
public class OwnedDevices {

    private final AccountService accounts;
    private final DeviceRepository devices;
    private final DeviceOperationalMetrics metrics;

    public Device find(AuthenticatedUser user, UUID id) {
        Account account = accounts.currentAccount(user);
        return devices.findByIdAndAccountId(id, account.getId()).orElseThrow(() -> {
            metrics.ownershipRejected();
            return new NotFoundException(DeviceMessages.DEVICE_NOT_FOUND);
        });
    }

    /** Locks the active account first and then the device. */
    @Transactional
    public Device lock(AuthenticatedUser user, UUID id) {
        Account account = accounts.lockActiveAccount(user);
        return devices
            .lockOwned(id, account.getId())
            .orElseThrow(() -> new NotFoundException(DeviceMessages.DEVICE_NOT_FOUND));
    }
}
