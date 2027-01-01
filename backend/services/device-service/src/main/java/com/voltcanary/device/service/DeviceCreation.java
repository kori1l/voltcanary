package com.voltcanary.device.service;

import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.dto.DeviceRequest;
import com.voltcanary.device.dto.DeviceResponse;
import com.voltcanary.device.security.AuthenticatedUser;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DeviceCreation {

    private static final int MAX_KEY_CHARACTERS = 160;

    private final AccountService accounts;
    private final DeviceService devices;
    private final DeviceCreationTransaction receipts;

    private void validateKey(String key) {
        if (
            key == null ||
            key.isBlank() ||
            key.length() > MAX_KEY_CHARACTERS ||
            !key.equals(key.trim())
        ) {
            throw DeviceFailure.IDEMPOTENCY_KEY_INVALID.because(
                "Idempotency key must contain 1–160 characters without surrounding spaces"
            );
        }
    }

    public Optional<DeviceResponse> lookup(
        AuthenticatedUser actor,
        DeviceRequest request,
        String key
    ) {
        validateKey(key);
        if (actor.workspaceId() == null && accounts.findByUserId(actor.id()).isEmpty()) {
            return Optional.empty();
        }
        return receipts.lookup(actor, accounts.currentAccount(actor).getId(), request, key);
    }

    public DeviceResponse create(AuthenticatedUser actor, DeviceRequest request, String key) {
        if (key == null) {
            return devices.create(actor, request);
        }
        validateKey(key);
        // Preserve ordinary first-use account provisioning outside the receipt transaction.
        try {
            accounts.currentAccount(actor);
        } catch (DataIntegrityViolationException concurrentProvisioning) {
            if (accounts.findByUserId(actor.id()).isEmpty()) {
                throw concurrentProvisioning;
            }
        }
        return receipts.create(actor, accounts.currentAccount(actor).getId(), request, key);
    }
}
