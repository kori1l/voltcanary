package com.voltcanary.device.service;

import com.voltcanary.common.business.dashboard.DashboardScopeMode;
import com.voltcanary.common.business.dashboard.DashboardScopePolicy;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.security.ResourceAuthorizationPolicy;
import com.voltcanary.device.dto.DashboardScopeRequest;
import com.voltcanary.device.dto.DashboardScopeResponse;
import com.voltcanary.device.repository.DashboardScopeRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class DashboardScopeReadService {

    private final AccountService accounts;
    private final DashboardScopeRepository repository;
    private final com.voltcanary.device.workspace.WorkspaceResourceAccess workspace;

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
            throw new ResponseStatusException(
                HttpStatus.UNPROCESSABLE_CONTENT,
                "Invalid or oversized typed dashboard scope"
            );
        }
        if (
            request.mode() == DashboardScopeMode.FIXED &&
            request.deviceIds().isEmpty() &&
            request.locationIds().isEmpty()
        ) {
            throw new ResponseStatusException(
                HttpStatus.UNPROCESSABLE_CONTENT,
                "Fixed scope requires explicit resource IDs"
            );
        }
        var account = accounts
            .findByUserId(actor.id())
            .filter(candidate -> candidate.getStatus() == AccountStatus.ACTIVE)
            .orElseThrow(() ->
                new ResponseStatusException(HttpStatus.FORBIDDEN, "Active account is required")
            );
        if (request.workspaceId() != null) {
            if (request.accountId() == null || workspace == null) throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Explicit workspace account required"
            );
            var decision = workspace.resolve(
                request.workspaceId(),
                request.accountId(),
                actor.id(),
                request.action() == null ? ResourceAction.DEVICE_READ : request.action()
            );
            var result = repository.resolve(
                actor.id(),
                request.accountId(),
                request,
                decision.deviceIds()
            );
            return new DashboardScopeResponse(
                result.userId(),
                result.accountId(),
                result.evaluatedCount(),
                result.evaluatedCount(),
                0,
                result.devices(),
                result.locations(),
                false,
                result.resolvedAt(),
                request.workspaceId(),
                decision.fingerprint()
            );
        }
        return repository.resolve(actor.id(), account.getId(), request);
    }
}
