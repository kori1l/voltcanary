package com.voltcanary.alert.service;

import com.voltcanary.alert.config.AlertAuthorizationProperties;
import com.voltcanary.alert.config.AlertInternalProperties;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.security.OrganizationCapability;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.web.OrganizationAccess;
import com.voltcanary.common.web.OrganizationSelection;
import com.voltcanary.common.security.UserRole;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@Service
@Slf4j
public class AlertAccessService {

    private final AlertAuthorizationProperties properties;
    private final RestClient restClient;
    private final String internalServiceToken;

    public AlertAccessService(
        AlertAuthorizationProperties properties,
        RestClient.Builder restClientBuilder,
        AlertInternalProperties internalProperties
    ) {
        this.properties = properties;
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
        } catch (Exception exception) {
            log.warn(
                "alertAccessCheckFailed deviceId={} userId={} reason={}",
                deviceId,
                userId,
                exception.getClass().getSimpleName()
            );
            throw new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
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
                throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Device owner snapshot unavailable"
                );
            }
            return response.accountId();
        } catch (Exception exception) {
            log.warn(
                "alertDeviceOwnerLookupFailed deviceId={} reason={}",
                deviceId,
                exception.getClass().getSimpleName()
            );
            throw new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Device owner lookup unavailable"
            );
        }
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
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Device not found");
            }
            log.warn(
                "alertDeviceRuleContextLookupFailed deviceId={} status={} reason={}",
                deviceId,
                exception.getStatusCode().value(),
                exception.getClass().getSimpleName()
            );
            throw new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Device metadata unavailable"
            );
        } catch (Exception exception) {
            log.warn(
                "alertDeviceRuleContextLookupFailed deviceId={} reason={}",
                deviceId,
                exception.getClass().getSimpleName()
            );
            throw new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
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
            throw new ResponseStatusException(
                HttpStatus.UNAUTHORIZED,
                "Missing authenticated user"
            );
        }
        if (!canReadDevice(deviceId, userId, role, correlationId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Alert not found");
        }
    }

    public void requireAuthenticated(String userId) {
        if (properties.isEnabled() && (userId == null || userId.isBlank())) {
            throw new ResponseStatusException(
                HttpStatus.UNAUTHORIZED,
                "Missing authenticated user"
            );
        }
    }

    public void requirePrivileged(String userId, UserRole role) {
        requireAuthenticated(userId);
        if (!isPrivileged(role)) {
            throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Support or admin role is required"
            );
        }
    }

    public UUID accountScope(String userId) {
        requireAuthenticated(userId);
        return properties.isEnabled() ? ownAccount(userId) : null;
    }

    public void requireRuleResource(com.voltcanary.alert.domain.AlertRule rule) {
        if (OrganizationSelection.current() == null) return;
        switch (rule.getScopeType()) {
            case FLEET, DEVICE_TYPE -> {
                return;
            }
            case DEVICE, LOCATION -> {
                try {
                    Boolean owned = restClient.get()
                        .uri("/internal/accounts/{account}/resources/{kind}/{id}",
                            rule.getAccountId(), rule.getScopeType().name(), rule.getScopeId())
                        .header("X-Internal-Service-Token", internalServiceToken)
                        .retrieve().body(Boolean.class);
                    if (!Boolean.TRUE.equals(owned)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
                } catch (org.springframework.web.client.RestClientException unavailable) {
                    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
                }
            }
        }
    }

    public UUID organizationAccount(String userId, UUID workspace, OrganizationCapability capability) {
        requireAuthenticated(userId);
        var attributes = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (!(attributes instanceof org.springframework.web.context.request.ServletRequestAttributes servlet)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        String authorization = servlet.getRequest().getHeader(org.springframework.http.HttpHeaders.AUTHORIZATION);
        if (authorization == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        try {
            var binding = restClient.get().uri(OrganizationAccess.path(workspace, capability))
                .header(org.springframework.http.HttpHeaders.AUTHORIZATION, authorization)
                .retrieve().body(OrganizationAccess.class);
            if (binding == null || !binding.matches(workspace, UUID.fromString(userId), capability)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            }
            return binding.accountId();
        } catch (org.springframework.web.client.HttpClientErrorException denied) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        } catch (org.springframework.web.client.RestClientException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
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
            ) throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Active owned account required"
            );
            if (response.accountId() == null) throw new IllegalArgumentException(
                "Account snapshot has no account ID"
            );
            return response.accountId();
        } catch (ResponseStatusException denied) {
            throw denied;
        } catch (Exception unavailable) {
            throw new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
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
        var client = new com.voltcanary.alert.client.WorkspaceGrantClient(
            restClient,
            internalServiceToken
        );
        if (
            !client
                .require(authorization, workspace, account, user, action, java.util.Set.of(device))
                .contains(device)
        ) {
            throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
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
