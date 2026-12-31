package com.voltcanary.device.service;

import com.voltcanary.device.config.InternalServiceAuth;
import com.voltcanary.device.domain.Account;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.dto.AccountLifecycleRequest;
import com.voltcanary.device.dto.AccountLifecycleStatusResponse;
import com.voltcanary.device.dto.AccountLifecycleSyncResponse;
import com.voltcanary.device.dto.DeviceMetadataResponse;
import com.voltcanary.device.repository.DeviceRepository;
import com.voltcanary.device.repository.DeviceTypeRepository;
import com.voltcanary.device.service.AccountService;
import jakarta.validation.Valid;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@org.springframework.stereotype.Service
@RequiredArgsConstructor
public class InternalDeviceQueries {

    private static final int MAX_LIFECYCLE_USERS = 100;

    private final DeviceRepository deviceRepository;
    private final DeviceTypeRepository deviceTypeRepository;
    private final AccountService accountService;
    private final InternalServiceAuth internalServiceAuth;
    private final com.voltcanary.device.service.DeviceDeletionService deletions;

    public Map<String, Object> deletion(String token, UUID deviceId) {
        internalServiceAuth.require(token);
        return deletions.internalReceipt(deviceId);
    }

    public Map<String, String> ping() {
        return Map.of("status", "ok", "service", "device-service");
    }

    public Map<String, Boolean> deviceAccess(String internalToken, UUID deviceId, UUID userId) {
        internalServiceAuth.require(internalToken);
        return Map.of(
            "allowed",
            deviceRepository.existsByIdAndAccountUserId(deviceId, userId) ||
                deletions.retainedAccess(deviceId, userId)
        );
    }

    public Map<String, String> deviceOwner(String internalToken, UUID deviceId) {
        internalServiceAuth.require(internalToken);
        Device device = deviceRepository
            .findById(deviceId)
            .orElseThrow(() -> DeviceFailure.DEVICE_NOT_FOUND.because("Device not found"));
        return Map.of(
            "deviceId",
            device.getId().toString(),
            "accountId",
            device.getAccountId().toString()
        );
    }

    public DeviceMetadataResponse deviceMetadata(String internalToken, UUID deviceId) {
        internalServiceAuth.require(internalToken);
        Device device = deviceRepository
            .findById(deviceId)
            .orElseThrow(() -> DeviceFailure.DEVICE_NOT_FOUND.because("Device not found"));
        String deviceType = deviceTypeRepository
            .findById(device.getDeviceTypeId())
            .orElseThrow(() -> DeviceFailure.DEVICE_TYPE_NOT_FOUND.because("Device type not found"))
            .getCode();
        return new DeviceMetadataResponse(
            device.getId(),
            device.getAccountId(),
            device.getLocationId(),
            deviceType,
            device.getStatus()
        );
    }

    public AccountLifecycleSyncResponse syncAccountLifecycle(
        String internalToken,
        UUID userId,
        @Valid AccountLifecycleRequest request
    ) {
        internalServiceAuth.require(internalToken);
        var account = accountService.syncUser(userId, request.email(), request.status());
        return new AccountLifecycleSyncResponse(account.getId(), account.getStatus());
    }

    public AccountLifecycleStatusResponse accountLifecycle(String internalToken, UUID userId) {
        internalServiceAuth.require(internalToken);
        Account account = accountService
            .findByUserId(userId)
            .orElseThrow(() -> DeviceFailure.ACCOUNT_NOT_FOUND.because("Account not found"));
        return lifecycle(account);
    }

    /** Users without an account are left out of the answer. */
    public List<AccountLifecycleStatusResponse> accountLifecycles(
        String internalToken,
        List<UUID> userIds
    ) {
        internalServiceAuth.require(internalToken);
        if (
            userIds == null ||
            userIds.isEmpty() ||
            userIds.size() > MAX_LIFECYCLE_USERS ||
            userIds.stream().anyMatch(Objects::isNull)
        ) {
            throw DeviceFailure.ACCOUNT_LIFECYCLE_REQUEST_INVALID.because(
                "Request the lifecycle of 1 to 100 users"
            );
        }
        return accountService
            .findByUserIds(userIds)
            .stream()
            .map(InternalDeviceQueries::lifecycle)
            .toList();
    }

    private static AccountLifecycleStatusResponse lifecycle(Account account) {
        return new AccountLifecycleStatusResponse(
            account.getUserId(),
            account.getId(),
            account.getStatus()
        );
    }
}
