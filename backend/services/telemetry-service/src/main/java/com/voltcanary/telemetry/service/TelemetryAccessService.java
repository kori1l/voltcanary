package com.voltcanary.telemetry.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.web.InternalServiceToken;
import com.voltcanary.common.web.OrganizationSelection;
import com.voltcanary.telemetry.config.TelemetryAuthorizationProperties;
import com.voltcanary.telemetry.domain.TelemetryFailure;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Service
@Slf4j
public class TelemetryAccessService {

    private final TelemetryAuthorizationProperties properties;
    private final RestClient restClient;
    private final String internalServiceToken;

    public TelemetryAccessService(
        TelemetryAuthorizationProperties properties,
        RestClient.Builder restClientBuilder
    ) {
        this.properties = properties;
        this.restClient = restClientBuilder.baseUrl(properties.getDeviceServiceBaseUrl()).build();
        this.internalServiceToken = properties.getInternalServiceToken();
    }

    public void requireReadAccess(UUID deviceId, String userId, String role, String correlationId) {
        UUID workspace = OrganizationSelection.current();
        if (workspace != null) {
            requireCompanyRead(workspace, deviceId);
            return;
        }
        if (!properties.isEnabled()) {
            return;
        }
        if (userId == null || userId.isBlank()) {
            throw new ApplicationFailure(
                TelemetryFailure.USER_REQUIRED,
                "Missing authenticated user"
            );
        }
        try {
            var decision = restClient
                .get()
                .uri("/internal/devices/{deviceId}/access?userId={userId}", deviceId, userId)
                .header("X-Correlation-Id", correlationId == null ? "" : correlationId)
                .header("X-Internal-Service-Token", internalServiceToken)
                .retrieve()
                .onStatus(HttpStatusCode::is4xxClientError, (request, response) -> {
                    throw denied();
                })
                .body(JsonNode.class);
            if (decision == null || !decision.path("allowed").asBoolean(false)) {
                throw denied();
            }
        } catch (ApplicationFailure exception) {
            throw exception;
        } catch (RuntimeException exception) {
            log.warn(
                "telemetryAccessCheckFailed deviceId={} userId={} reason={}",
                deviceId,
                userId,
                exception.getClass().getSimpleName()
            );
            throw new ApplicationFailure(
                TelemetryFailure.DEVICE_AUTHORIZATION_UNAVAILABLE,
                "Device authorization unavailable",
                exception
            );
        }
    }

    public void requireReadAccess(
        UUID deviceId,
        String userId,
        String role,
        String correlationId,
        String callerInternalServiceToken
    ) {
        if (isValidInternalServiceToken(callerInternalServiceToken)) {
            return;
        }
        requireReadAccess(deviceId, userId, role, correlationId);
    }

    /** For routes that only other services call. A user has no way around the token here. */
    public void requireInternalService(String callerInternalServiceToken) {
        if (!isValidInternalServiceToken(callerInternalServiceToken)) {
            throw new ApplicationFailure(
                TelemetryFailure.INTERNAL_TOKEN_REQUIRED,
                "Internal service token required"
            );
        }
    }

    private static ApplicationFailure denied() {
        return new ApplicationFailure(
            TelemetryFailure.DEVICE_ACCESS_DENIED,
            "Device access denied"
        );
    }

    private void requireCompanyRead(UUID workspace, UUID device) {
        if (
            !(RequestContextHolder.getRequestAttributes() instanceof
                ServletRequestAttributes request)
        ) {
            throw new ApplicationFailure(
                TelemetryFailure.ORGANIZATION_REQUEST_REQUIRED,
                "Organization access requires a current request"
            );
        }
        String bearer = request.getRequest().getHeader(HttpHeaders.AUTHORIZATION);
        if (bearer == null) {
            throw new ApplicationFailure(
                TelemetryFailure.ORGANIZATION_TOKEN_REQUIRED,
                "Organization access requires a user token"
            );
        }
        try {
            Boolean allowed = restClient
                .get()
                .uri(
                    "/workspaces/{workspace}/resource-accounts/organization/telemetry/{device}",
                    workspace,
                    device
                )
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .retrieve()
                .body(Boolean.class);
            if (!Boolean.TRUE.equals(allowed)) {
                throw new ApplicationFailure(
                    TelemetryFailure.ORGANIZATION_ACCESS_DENIED,
                    "Organization device access denied"
                );
            }
        } catch (HttpClientErrorException refused) {
            throw new ApplicationFailure(
                TelemetryFailure.ORGANIZATION_ACCESS_DENIED,
                "Organization device access denied",
                refused
            );
        } catch (RestClientException unavailable) {
            throw new ApplicationFailure(
                TelemetryFailure.ORGANIZATION_AUTHORIZATION_UNAVAILABLE,
                "Organization authorization unavailable",
                unavailable
            );
        }
    }

    private boolean isValidInternalServiceToken(String callerInternalServiceToken) {
        return InternalServiceToken.matches(internalServiceToken, callerInternalServiceToken);
    }
}
