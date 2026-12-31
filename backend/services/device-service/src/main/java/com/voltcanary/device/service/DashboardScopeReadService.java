package com.voltcanary.device.service;

import com.voltcanary.common.business.dashboard.DashboardScopeMode;
import com.voltcanary.common.business.dashboard.DashboardScopePolicy;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.security.ResourceAuthorizationPolicy;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.dto.DashboardScopeRequest;
import com.voltcanary.device.dto.DashboardScopeResponse;
import com.voltcanary.device.repository.DashboardScopeRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.workspace.WorkspaceResourceAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DashboardScopeReadService {

    private final AccountService accounts;
    private final DashboardScopeRepository repository;
    private final WorkspaceResourceAccess workspace;

    public DashboardScopeResponse read(AuthenticatedUser actor, DashboardScopeRequest request) {
        if (
            request == null ||
            request.mode() == null ||
            request.deviceIds().size() > ResourceAuthorizationPolicy.MAX_DEVICES_PER_DECISION ||
            request.locationIds().size() > DashboardScopePolicy.MAX_LOCATION_IDS ||
            request.deviceTypes().size() > DashboardScopePolicy.MAX_DEVICE_TYPES ||
            request.locationTags().size() > DashboardScopePolicy.MAX_LOCATION_TAGS ||
            request
                .deviceTypes()
                .stream()
                .anyMatch(
                    value -> value.length() > DashboardScopePolicy.MAX_METADATA_KEY_CHARACTERS
                ) ||
            request
                .locationTags()
                .stream()
                .anyMatch(
                    value -> value.length() > DashboardScopePolicy.MAX_METADATA_KEY_CHARACTERS
                )
        ) {
            throw DeviceFailure.DASHBOARD_SCOPE_INVALID.because(
                "Invalid or oversized typed dashboard scope"
            );
        }
        if (
            request.mode() == DashboardScopeMode.FIXED &&
            request.deviceIds().isEmpty() &&
            request.locationIds().isEmpty()
        ) {
            throw DeviceFailure.DASHBOARD_SCOPE_INVALID.because(
                "Fixed scope requires explicit resource IDs"
            );
        }
        var account = accounts
            .findByUserId(actor.id())
            .filter(candidate -> candidate.getStatus() == AccountStatus.ACTIVE)
            .orElseThrow(() ->
                DeviceFailure.ACTIVE_ACCOUNT_REQUIRED.because("Active account is required")
            );
        if (request.workspaceId() != null) {
            if (request.accountId() == null || workspace == null) {
                throw DeviceFailure.WORKSPACE_CONTEXT_REQUIRED.because(
                    "Explicit workspace account required"
                );
            }
            var decision = workspace.resolve(
                request.workspaceId(),
                request.accountId(),
                actor.id(),
                request.action() == null ? ResourceAction.DEVICE_READ : request.action()
            );
            return DashboardScopeResponse.ofMember(
                actor.id(),
                request.accountId(),
                repository.resolve(request.accountId(), request.selection(), decision.deviceIds()),
                request.workspaceId(),
                decision.fingerprint()
            );
        }
        return DashboardScopeResponse.ofOwner(
            actor.id(),
            account.getId(),
            repository.resolve(account.getId(), request.selection(), null)
        );
    }
}
