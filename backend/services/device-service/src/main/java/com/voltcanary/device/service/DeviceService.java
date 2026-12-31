package com.voltcanary.device.service;

import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.device.domain.Account;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.domain.DeviceType;
import com.voltcanary.device.domain.InvalidRequestException;
import com.voltcanary.device.dto.DeviceRequest;
import com.voltcanary.device.dto.DeviceResponse;
import com.voltcanary.device.exception.NotFoundException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.repository.DeviceRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creates and edits the devices of the current account. */
@Service
@RequiredArgsConstructor
public class DeviceService {

    private final AccountService accounts;
    private final LocationService locations;
    private final DeviceRepository devices;
    private final com.voltcanary.device.commercial.DeviceAdmission admission;
    private final DeviceDescriptions descriptions;
    private final DeviceChanges changes;
    private final Clock clock;

    @Transactional
    public DeviceResponse create(AuthenticatedUser user, DeviceRequest request) {
        Account account = accounts.currentAccount(user);
        return create(user, request, account, admission.begin(account.getId(), 1));
    }

    DeviceResponse create(
        AuthenticatedUser user,
        DeviceRequest request,
        Account account,
        com.voltcanary.device.commercial.DeviceAdmission.Batch batch
    ) {
        DeviceType deviceType = descriptions.type(request.type());
        if (request.locationId() != null) {
            locations.findOwned(user, request.locationId());
        }

        Instant now = clock.instant();
        Device device = new Device();
        device.setId(UUID.randomUUID());
        device.setAccountId(account.getId());
        device.setLocationId(request.locationId());
        device.setDeviceTypeId(deviceType.getId());
        device.setName(normalizeRequired(request.name(), "name"));
        device.setManufacturer(normalizeOptional(request.manufacturer()));
        device.setModel(normalizeOptional(request.model()));
        device.setMetadataJson(descriptions.metadataJson(request.metadata()));
        device.setStatus(DeviceStatus.ACTIVE);
        device.setCreatedAt(now);
        device.setUpdatedAt(now);

        admission.consume(batch, device.getId());
        Device saved = devices.save(device);
        changes.created(user, saved);
        return descriptions.describe(saved, deviceType);
    }

    @Transactional
    public DeviceResponse update(AuthenticatedUser user, UUID id, DeviceRequest request) {
        Device device = devices
            .lockOwned(id, accounts.currentAccount(user).getId())
            .orElseThrow(() -> new NotFoundException(DeviceMessages.DEVICE_NOT_FOUND));
        var previous = DeviceChanges.snapshot(device);
        DeviceType deviceType = descriptions.type(request.type());
        if (
            !device.getDeviceTypeId().equals(deviceType.getId()) &&
            devices.countEnabledVariableBindings(device.getId()) > 0
        ) {
            throw DeviceFailure.DEVICE_TYPE_IN_USE.because(
                "Disable device variable bindings before changing device type"
            );
        }
        if (request.locationId() != null) {
            locations.findOwned(user, request.locationId());
        }

        device.setLocationId(request.locationId());
        device.setDeviceTypeId(deviceType.getId());
        device.setName(normalizeRequired(request.name(), "name"));
        device.setManufacturer(normalizeOptional(request.manufacturer()));
        device.setModel(normalizeOptional(request.model()));
        device.setMetadataJson(descriptions.metadataJson(request.metadata()));
        device.setUpdatedAt(clock.instant());

        Device saved = devices.save(device);
        changes.updated(user, saved, previous);
        return descriptions.describe(saved, deviceType);
    }

    static String normalizeRequired(String value, String field) {
        String normalized = normalizeOptional(value);
        if (normalized == null) {
            throw new InvalidRequestException(DeviceMessages.FIELD_REQUIRED, field);
        }
        return normalized;
    }

    private static String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
