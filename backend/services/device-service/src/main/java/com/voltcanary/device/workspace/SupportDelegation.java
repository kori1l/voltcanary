package com.voltcanary.device.workspace;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.security.WorkspaceRole;
import com.voltcanary.common.web.OrganizationAudit;
import com.voltcanary.common.web.OrganizationAudit.Action;
import com.voltcanary.common.web.OrganizationAudit.Snapshot;
import com.voltcanary.common.web.ResourceActionJsonDeserializer;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.repository.AccountRepository;
import com.voltcanary.device.repository.DeviceRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.security.DeviceActorRole;
import com.voltcanary.device.workspace.SupportGrantRepository.Grant;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SupportDelegation {

    private static final Duration MAX_DURATION = Duration.ofHours(24);
    private static final int MAX_REASON_LENGTH = 300;
    private static final Set<ResourceAction> READ_ONLY = Set.of(
        ResourceAction.DEVICE_READ,
        ResourceAction.TELEMETRY_READ
    );

    public record Request(
        UUID support,
        UUID deviceId,
        @JsonDeserialize(using = ResourceActionJsonDeserializer.class) ResourceAction action,
        String reason,
        Instant expiresAt,
        boolean reviewed
    ) {}

    public record Diagnostic(UUID deviceId, DeviceStatus status) {}

    private final OrganizationAccounts organizations;
    private final CurrentWorkspaceMembership identity;
    private final SupportGrantRepository grants;
    private final AccountRepository accounts;
    private final DeviceRepository devices;
    private final OrganizationAudit audit;
    private final Clock clock;

    private UUID owner(UUID actor, UUID workspace) {
        var binding = organizations.current(actor, workspace);
        if (binding.membership().role() != WorkspaceRole.OWNER) {
            throw DeviceFailure.ORGANIZATION_OWNER_REQUIRED.because("Organization owner required");
        }
        return binding.accountId();
    }

    public List<Grant> list(UUID actor, UUID workspace) {
        return grants.list(workspace, owner(actor, workspace));
    }

    @Transactional
    public Grant approve(UUID actor, UUID workspace, Request request) {
        UUID account = owner(actor, workspace);
        Instant now = clock.instant();
        if (
            !request.reviewed() ||
            request.support() == null ||
            actor.equals(request.support()) ||
            request.deviceId() == null ||
            request.action() == null ||
            !READ_ONLY.contains(request.action()) ||
            request.reason() == null ||
            request.reason().isBlank() ||
            request.reason().length() > MAX_REASON_LENGTH ||
            request.expiresAt() == null ||
            !request.expiresAt().isAfter(now) ||
            request.expiresAt().isAfter(now.plus(MAX_DURATION))
        ) {
            throw DeviceFailure.SUPPORT_REQUEST_INVALID.because("Invalid support request");
        }
        if (
            !identity.activeSupport(request.support()) ||
            devices.findByIdAndAccountId(request.deviceId(), account).isEmpty()
        ) {
            throw DeviceFailure.SUPPORT_ACCESS_DENIED.because(
                "Active support user and owned device required"
            );
        }
        Grant grant = new Grant(
            UUID.randomUUID(),
            actor,
            request.support(),
            request.deviceId(),
            request.action(),
            request.expiresAt(),
            null
        );
        grants.save(workspace, account, grant, request.reason().strip());
        audit.record(
            workspace,
            account,
            actor,
            grant.id(),
            Action.SUPPORT_APPROVED,
            null,
            new Snapshot(grant.deviceId(), true, null, null, grant.expiresAt())
        );
        return grant;
    }

    @Transactional
    public void revoke(UUID actor, UUID workspace, UUID id) {
        UUID account = owner(actor, workspace);
        if (!grants.revoke(workspace, account, id)) {
            throw DeviceFailure.SUPPORT_GRANT_NOT_FOUND.because("Support grant not found");
        }
        audit.record(
            workspace,
            account,
            actor,
            id,
            Action.SUPPORT_REVOKED,
            new Snapshot(null, true, null, null, null),
            new Snapshot(null, false, null, null, null)
        );
    }

    @Transactional(noRollbackFor = ApplicationFailure.class)
    public Diagnostic read(
        AuthenticatedUser user,
        UUID workspace,
        UUID device,
        ResourceAction action
    ) {
        var account = accounts
            .findByOrganizationWorkspaceId(workspace)
            .orElseThrow(() ->
                DeviceFailure.SUPPORT_ACCESS_DENIED.because("Support access denied")
            );
        boolean allowed =
            account.getStatus() == AccountStatus.ACTIVE &&
            user.role() == DeviceActorRole.SUPPORT &&
            identity.activeSupport(user.id()) &&
            grants.permits(workspace, account.getId(), user.id(), device, action);
        audit.record(
            workspace,
            account.getId(),
            user.id(),
            device,
            allowed ? Action.SUPPORT_READ : Action.SUPPORT_DENIED,
            null,
            null
        );
        if (!allowed) {
            throw DeviceFailure.SUPPORT_ACCESS_DENIED.because("Support access denied");
        }
        var current = devices
            .findByIdAndAccountId(device, account.getId())
            .orElseThrow(() ->
                DeviceFailure.SUPPORT_ACCESS_DENIED.because("Support access denied")
            );
        return new Diagnostic(device, current.getStatus());
    }
}
