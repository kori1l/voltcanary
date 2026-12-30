package com.voltcanary.telemetry.service;

import com.voltcanary.telemetry.config.TelemetryAuthorizationProperties;
import com.voltcanary.common.web.OrganizationSelection;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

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
            throw new ResponseStatusException(
                HttpStatus.UNAUTHORIZED,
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
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Device access denied");
                })
                .body(com.fasterxml.jackson.databind.JsonNode.class);
            if (
                decision == null || !decision.path("allowed").asBoolean(false)
            ) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Device access denied");
        } catch (ResponseStatusException exception) {
            throw exception;
        } catch (Exception exception) {
            log.warn(
                "telemetryAccessCheckFailed deviceId={} userId={} reason={}",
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

    private void requireCompanyRead(UUID workspace, UUID device) {
        var attributes = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (!(attributes instanceof org.springframework.web.context.request.ServletRequestAttributes request)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        String bearer = request.getRequest().getHeader(org.springframework.http.HttpHeaders.AUTHORIZATION);
        if (bearer == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        try {
            Boolean allowed = restClient.get()
                .uri("/workspaces/{workspace}/resource-accounts/organization/telemetry/{device}", workspace, device)
                .header(org.springframework.http.HttpHeaders.AUTHORIZATION, bearer)
                .retrieve().body(Boolean.class);
            if (!Boolean.TRUE.equals(allowed)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        } catch (org.springframework.web.client.HttpClientErrorException denied) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        } catch (org.springframework.web.client.RestClientException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    private boolean isValidInternalServiceToken(String callerInternalServiceToken) {
        return (
            callerInternalServiceToken != null &&
            !callerInternalServiceToken.isBlank() &&
            callerInternalServiceToken.equals(internalServiceToken)
        );
    }
}
