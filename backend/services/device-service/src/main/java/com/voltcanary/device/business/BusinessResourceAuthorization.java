package com.voltcanary.device.business;

import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.device.domain.Account;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.repository.DeviceRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.service.AccountService;
import com.voltcanary.device.workspace.WorkspaceResourceAccess;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class BusinessResourceAuthorization {

    private final AccountService accounts;
    private final DeviceRepository devices;
    private final WorkspaceResourceAccess workspace;

    public UUID account(
        AuthenticatedUser actor,
        UUID accountId,
        UUID workspaceId,
        ResourceAction action
    ) {
        Account own = accounts
            .findByUserId(actor.id())
            .filter(a -> a.getStatus() == AccountStatus.ACTIVE)
            .orElseThrow(() ->
                DeviceFailure.ACTIVE_ACCOUNT_REQUIRED.because("Active account required")
            );
        UUID account = accountId == null ? own.getId() : accountId;
        if (workspaceId == null) {
            if (!own.getId().equals(account)) throw DeviceFailure.ACCOUNT_ACCESS_DENIED.because(
                "Account access unavailable"
            );
        } else if (
            workspace.resolve(workspaceId, account, actor.id(), action).deviceIds().isEmpty()
        ) {
            throw DeviceFailure.SCOPED_CAPABILITY_REQUIRED.because(
                "Explicit scoped capability required"
            );
        }
        return account;
    }

    public void device(
        AuthenticatedUser actor,
        UUID accountId,
        UUID workspaceId,
        ResourceAction action,
        UUID deviceId
    ) {
        UUID account = account(actor, accountId, workspaceId, action);
        if (
            devices.findByIdAndAccountId(deviceId, account).isEmpty() ||
            (workspaceId != null &&
                !workspace
                    .resolve(workspaceId, account, actor.id(), action)
                    .deviceIds()
                    .contains(deviceId))
        ) {
            throw DeviceFailure.DEVICE_ACCESS_DENIED.because("Device capability unavailable");
        }
    }

    public Set<UUID> subset(
        AuthenticatedUser actor,
        UUID accountId,
        UUID workspaceId,
        ResourceAction action,
        Set<UUID> requested
    ) {
        UUID account = account(actor, accountId, workspaceId, action);
        if (workspaceId == null) return devices.findIdsInAccount(account, requested);
        Set<UUID> result = new java.util.HashSet<>(requested);
        result.retainAll(workspace.resolve(workspaceId, account, actor.id(), action).deviceIds());
        return Set.copyOf(result);
    }
}
