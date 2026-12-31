package com.voltcanary.device.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.device.commercial.DemoDeviceRemoval;
import com.voltcanary.device.domain.DeviceDeletionReceipt;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.dto.DeviceResponse;
import com.voltcanary.device.repository.AccountRowRepository;
import com.voltcanary.device.repository.DeviceDeletionRepository;
import com.voltcanary.device.repository.DeviceDeletionRepository.NewDeletion;
import com.voltcanary.device.repository.DeviceRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DeviceDeletionService implements DemoDeviceRemoval {

    private final DeviceDeletionRepository deletions;
    private final AccountRowRepository accountRows;
    private final DeviceStatusTransitions transitions;
    private final DeviceRepository registry;
    private final RetiredDeviceSources sources;
    private final AccountService accounts;
    private final ObjectMapper mapper;
    private final Clock clock;

    @Transactional
    public DeviceDeletionReceipt begin(AuthenticatedUser user, UUID id, boolean deleteHistory) {
        UUID account = accounts.currentAccount(user).getId();
        registry.flush();
        accountRows.lock(account);
        var prior = list(user)
            .stream()
            .filter(row -> row.deviceId().equals(id))
            .findFirst();
        if (prior.isPresent()) {
            if (
                prior.get().deleteHistory() != deleteHistory
            ) throw DeviceFailure.DELETION_ALREADY_CONFIRMED.because(
                "Deletion history policy is already confirmed"
            );
            return prior.get();
        }
        var device = registry
            .lockOwned(id, account)
            .orElseThrow(() -> DeviceFailure.DEVICE_NOT_FOUND.because("Device not found"));
        retire(device, user, deleteHistory);
        return receipt(user, id);
    }

    @Override
    @Transactional
    public boolean retireDemo(UUID account, UUID id, UUID system) {
        var device = registry.lockOwned(id, account).orElse(null);
        if (
            device == null ||
            !deletions.temporaryDemo(id, account) ||
            !sources.lockSimulatorsOnly(id)
        ) return false;
        retire(
            device,
            new AuthenticatedUser(
                system,
                null,
                com.voltcanary.device.security.DeviceActorRole.USER
            ),
            true
        );
        return true;
    }

    private void retire(
        com.voltcanary.device.domain.Device device,
        AuthenticatedUser user,
        boolean deleteHistory
    ) {
        UUID account = device.getAccountId();
        UUID id = device.getId();
        Instant now = clock.instant();
        List<String> sourceIds = sources.revokeAll(account, id, now);
        DeviceResponse snapshot = transitions.transitionLocked(
            user,
            device,
            com.voltcanary.common.events.device.DeviceStatus.DECOMMISSIONED
        );
        device.setDeletedAt(now);
        registry.save(device);
        deletions.insert(
            new NewDeletion(
                id,
                account,
                user.id(),
                snapshot.name(),
                snapshot.type(),
                deleteHistory,
                json(sourceIds)
            ),
            now
        );
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<DeviceDeletionReceipt> list(AuthenticatedUser user) {
        return deletions.findByAccount(accounts.currentAccount(user).getId());
    }

    public DeviceDeletionReceipt receipt(AuthenticatedUser user, UUID id) {
        return list(user)
            .stream()
            .filter(row -> row.deviceId().equals(id))
            .findFirst()
            .orElseThrow(() -> DeviceFailure.DELETION_NOT_FOUND.because("Deletion not found"));
    }

    public boolean retainedAccess(UUID device, UUID user) {
        return deletions.historyRetainedFor(device, user);
    }

    public Map<String, Object> internalReceipt(UUID id) {
        boolean deleteHistory = deletions
            .deletesHistory(id)
            .orElseThrow(() -> DeviceFailure.DELETION_NOT_FOUND.because("Deletion not found"));
        return Map.of(
            "deviceId",
            id,
            "deleteHistory",
            deleteHistory,
            "sourceIds",
            deletions.sourcesOf(id)
        );
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException invalid) {
            throw new IllegalArgumentException("Invalid deletion metadata", invalid);
        }
    }
}
