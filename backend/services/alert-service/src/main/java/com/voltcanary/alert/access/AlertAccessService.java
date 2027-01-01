package com.voltcanary.alert.access;

import com.voltcanary.alert.client.WorkspaceGrantClient;
import com.voltcanary.alert.config.AlertAuthorizationProperties;
import com.voltcanary.alert.config.AlertInternalProperties;
import com.voltcanary.alert.domain.AlertFailure;
import com.voltcanary.alert.domain.AlertRule;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.security.OrganizationCapability;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.security.UserRole;
import com.voltcanary.common.web.OrganizationAccess;
import com.voltcanary.common.web.OrganizationSelection;
import java.util.Set;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Service
@Slf4j
public class AlertAccessService {

    private final AlertAuthorizationProperties properties;
    private final RestClient restClient;
    private final String internalServiceToken;
    private final WorkspaceGrantClient workspaceGrants;

    public AlertAccessService(
        AlertAuthorizationProperties properties,
        RestClient.Builder restClientBuilder,
        AlertInternalProperties internalProperties,
        WorkspaceGrantClient workspaceGrants
    ) {
        this.properties = properties;
        this.workspaceGrants = workspaceGrants;
        this.internalServiceToken = internalProperties.getServiceToken();
        this.restClient = restClientBuilder.baseUrl(properties.getDeviceServiceBaseUrl()).build();
    }

    public boolean canReadDevice(
        UUID deviceId,
        String userId,
        UserRole role,
        String correlationId
    ) {
        if (!properties.isEnabled()) {
            return true;
        }
        if (userId == null || userId.isBlank()) {
            return false;
        }
        try {
            DeviceAccessResponse response = restClient
                .get()
                .uri("/internal/devices/{deviceId}/access?userId={userId}", deviceId, userId)
                .header("X-Correlation-Id", correlationId == null ? "" : correlationId)
                .header("X-Internal-Service-Token", internalServiceToken)
                .retrieve()
                .body(DeviceAccessResponse.class);
            return response != null && response.allowed();
        } catch (RestClientException exception) {
            log.warn(
                "alertAccessCheckFailed deviceId={} userId={} reason={}",
                deviceId,
                userId,
                exception.getClass().getSimpleName()
            );
            throw new ApplicationFailure(
                AlertFailure.DEVICE_AUTHORITY_UNAVAILABLE,
                "Device authorization unavailable"
            );
        }
    }

    public UUID resolveDeviceAccountId(UUID deviceId, String correlationId) {
        if (!properties.isEnabled()) {
            return null;
        }
        try {
            DeviceOwnerResponse response = restClient
                .get()
                .uri("/internal/devices/{deviceId}/owner", deviceId)
                .header("X-Correlation-Id", correlationId == null ? "" : correlationId)
                .header("X-Internal-Service-Token", internalServiceToken)
                .retrieve()
                .body(DeviceOwnerResponse.class);
            if (response == null || response.accountId() == null) {
                throw ownerUnavailable(deviceId, "MissingAccount");
            }
            return response.accountId();
        } catch (RestClientException exception) {
            throw ownerUnavailable(deviceId, exception.getClass().getSimpleName());
        }
    }

    private static ApplicationFailure ownerUnavailable(UUID deviceId, String reason) {
        log.warn("alertDeviceOwnerLookupFailed deviceId={} reason={}", deviceId, reason);
        return new ApplicationFailure(
            AlertFailure.DEVICE_OWNER_UNAVAILABLE,
            "Device owner lookup unavailable"
        );
    }

    public DeviceRuleContext resolveDeviceRuleContext(UUID deviceId, String correlationId) {
        if (!properties.isEnabled()) {
            return new DeviceRuleContext(deviceId, null, null, null, null);
        }
        try {
            return restClient
                .get()
                .uri("/internal/devices/{deviceId}/metadata", deviceId)
                .header("X-Correlation-Id", correlationId == null ? "" : correlationId)
                .header("X-Internal-Service-Token", internalServiceToken)
                .retrieve()
                .body(DeviceRuleContext.class);
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                throw new ApplicationFailure(AlertFailure.DEVICE_NOT_FOUND, "Device not found");
            }
            log.warn(
                "alertDeviceRuleContextLookupFailed deviceId={} status={} reason={}",
                deviceId,
                exception.getStatusCode().value(),
                exception.getClass().getSimpleName()
            );
            throw new ApplicationFailure(
                AlertFailure.DEVICE_METADATA_UNAVAILABLE,
                "Device metadata unavailable"
            );
        } catch (RestClientException exception) {
            log.warn(
                "alertDeviceRuleContextLookupFailed deviceId={} reason={}",
                deviceId,
                exception.getClass().getSimpleName()
            );
            throw new ApplicationFailure(
                AlertFailure.DEVICE_METADATA_UNAVAILABLE,
                "Device metadata unavailable"
            );
        }
    }

    public void requireReadAccess(
        UUID deviceId,
        String userId,
        UserRole role,
        String correlationId
    ) {
        if (!properties.isEnabled()) {
            return;
        }
        if (userId == null || userId.isBlank()) {
            throw new ApplicationFailure(AlertFailure.USER_MISSING, "Missing authenticated user");
        }
        if (!canReadDevice(deviceId, userId, role, correlationId)) {
            throw new ApplicationFailure(AlertFailure.ALERT_NOT_FOUND, "Alert not found");
        }
    }

    public void requireAuthenticated(String userId) {
        if (properties.isEnabled() && (userId == null || userId.isBlank())) {
            throw new ApplicationFailure(AlertFailure.USER_MISSING, "Missing authenticated user");
        }
    }

    public void requirePrivileged(String userId, UserRole role) {
        requireAuthenticated(userId);
        if (!isPrivileged(role)) {
            throw new ApplicationFailure(
                AlertFailure.PRIVILEGED_ROLE_REQUIRED,
                "Support or admin role is required"
            );
        }
    }

    public UUID accountScope(String userId) {
        requireAuthenticated(userId);
        return properties.isEnabled() ? ownAccount(userId) : null;
    }

    public void requireRuleResource(AlertRule rule) {
        if (OrganizationSelection.current() == null) {
            return;
        }
        switch (rule.getScopeType()) {
            case FLEET, DEVICE_TYPE -> {
                return;
            }
            case DEVICE, LOCATION -> {
                try {
                    Boolean owned = restClient
                        .get()
                        .uri(
                            "/internal/accounts/{account}/resources/{kind}/{id}",
                            rule.getAccountId(),
                            rule.getScopeType().name(),
                            rule.getScopeId()
                        )
                        .header("X-Internal-Service-Token", internalServiceToken)
                        .retrieve()
                        .body(Boolean.class);
                    if (!Boolean.TRUE.equals(owned)) {
                        throw new ApplicationFailure(
                            AlertFailure.RULE_RESOURCE_NOT_OWNED,
                            "Owned rule resource required"
                        );
                    }
                } catch (RestClientException unavailable) {
                    throw new ApplicationFailure(
                        AlertFailure.RESOURCE_AUTHORITY_UNAVAILABLE,
                        "Resource authority unavailable"
                    );
                }
            }
        }
    }

    public UUID organizationAccount(
        String userId,
        UUID workspace,
        OrganizationCapability capability
    ) {
        requireAuthenticated(userId);
        var attributes = RequestContextHolder.getRequestAttributes();
        if (!(attributes instanceof ServletRequestAttributes servlet)) {
            throw organizationDenied();
        }
        String authorization = servlet.getRequest().getHeader(HttpHeaders.AUTHORIZATION);
        if (authorization == null) {
            throw new ApplicationFailure(AlertFailure.USER_MISSING, "Missing authenticated user");
        }
        try {
            var binding = restClient
                .get()
                .uri(OrganizationAccess.path(workspace, capability))
                .header(HttpHeaders.AUTHORIZATION, authorization)
                .retrieve()
                .body(OrganizationAccess.class);
            if (
                binding == null || !binding.matches(workspace, UUID.fromString(userId), capability)
            ) {
                throw organizationDenied();
            }
            return binding.accountId();
        } catch (HttpClientErrorException denied) {
            throw organizationDenied();
        } catch (RestClientException unavailable) {
            throw new ApplicationFailure(
                AlertFailure.ORGANIZATION_AUTHORITY_UNAVAILABLE,
                "Organization access unavailable"
            );
        }
    }

    private static ApplicationFailure organizationDenied() {
        return new ApplicationFailure(
            AlertFailure.ORGANIZATION_ACCESS_DENIED,
            "Organization access required"
        );
    }

    public UUID ownAccount(String userId) {
        requireAuthenticated(userId);
        try {
            var response = restClient
                .get()
                .uri("/internal/accounts/users/{id}/lifecycle", userId)
                .header("X-Internal-Service-Token", internalServiceToken)
                .retrieve()
                .body(AccountSnapshot.class);
            if (
                response == null ||
                response.status() != AccountStatus.ACTIVE ||
                !UUID.fromString(userId).equals(response.userId())
            ) {
                throw new ApplicationFailure(
                    AlertFailure.ACTIVE_ACCOUNT_REQUIRED,
                    "Active owned account required"
                );
            }
            if (response.accountId() == null) {
                throw new IllegalArgumentException("Account snapshot has no account ID");
            }
            return response.accountId();
        } catch (RestClientException | IllegalArgumentException unavailable) {
            throw new ApplicationFailure(
                AlertFailure.ACCOUNT_AUTHORITY_UNAVAILABLE,
                "Account authorization unavailable"
            );
        }
    }

    public void workspaceAction(
        String authorization,
        UUID workspace,
        UUID account,
        UUID user,
        UUID device,
        ResourceAction action
    ) {
        if (
            !workspaceGrants
                .require(authorization, workspace, account, user, action, Set.of(device))
                .contains(device)
        ) {
            throw new ApplicationFailure(
                AlertFailure.WORKSPACE_ACTION_DENIED,
                "Explicit incident action grant required"
            );
        }
    }

    private boolean isPrivileged(UserRole role) {
        return role == UserRole.ADMIN || role == UserRole.SUPPORT;
    }

    private record AccountSnapshot(UUID userId, UUID accountId, AccountStatus status) {}

    private record DeviceAccessResponse(boolean allowed) {}

    private record DeviceOwnerResponse(UUID accountId) {}

    public record DeviceRuleContext(
        UUID deviceId,
        UUID accountId,
        UUID locationId,
        String type,
        DeviceStatus status
    ) {}
}
