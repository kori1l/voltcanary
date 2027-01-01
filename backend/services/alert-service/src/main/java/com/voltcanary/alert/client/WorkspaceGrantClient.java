package com.voltcanary.alert.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.alert.config.AlertAuthorizationProperties;
import com.voltcanary.alert.config.AlertInternalProperties;
import com.voltcanary.alert.domain.AlertFailure;
import com.voltcanary.common.business.dashboard.DashboardScopeMode;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.security.ResourceAuthorizationPolicy;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Service-authenticated recheck binds a signed caller to an explicit resource action. */
@Component
public class WorkspaceGrantClient {

    private final RestClient client;
    private final String serviceToken;

    public WorkspaceGrantClient(
        RestClient.Builder builder,
        AlertAuthorizationProperties authorization,
        AlertInternalProperties internal
    ) {
        this.client = builder.baseUrl(authorization.getDeviceServiceBaseUrl()).build();
        this.serviceToken = internal.getServiceToken();
    }

    public Set<UUID> require(
        String authorization,
        UUID workspace,
        UUID account,
        UUID user,
        ResourceAction action,
        Set<UUID> devices
    ) {
        if (
            authorization == null ||
            !authorization.startsWith("Bearer ") ||
            workspace == null ||
            account == null ||
            user == null ||
            devices.size() > ResourceAuthorizationPolicy.MAX_DEVICES_PER_DECISION
        ) {
            throw new ApplicationFailure(
                AlertFailure.WORKSPACE_ACTION_DENIED,
                "Explicit signed workspace action required"
            );
        }
        try {
            var body = Map.of(
                "mode",
                devices.isEmpty()
                    ? DashboardScopeMode.UNBOUND.name()
                    : DashboardScopeMode.FIXED.name(),
                "workspaceId",
                workspace,
                "accountId",
                account,
                "action",
                action.wireValue(),
                "deviceIds",
                devices
            );
            JsonNode response = client
                .post()
                .uri("/internal/dashboard/scope")
                .header("Authorization", authorization)
                .header("X-Internal-Service-Token", serviceToken)
                .body(body)
                .retrieve()
                .body(JsonNode.class);
            if (
                response == null ||
                !response.path("userId").asText().equals(user.toString()) ||
                !response.path("accountId").asText().equals(account.toString()) ||
                !response.path("devices").isArray()
            ) {
                throw new ApplicationFailure(
                    AlertFailure.WORKSPACE_ACTION_DENIED,
                    "Current workspace actor mismatch"
                );
            }
            Set<UUID> permitted = new HashSet<>();
            response
                .path("devices")
                .forEach(device -> permitted.add(UUID.fromString(device.path("id").asText())));
            if (!devices.containsAll(permitted)) {
                throw new ApplicationFailure(
                    AlertFailure.WORKSPACE_ACTION_DENIED,
                    "Unexpected workspace resource subset"
                );
            }
            return Set.copyOf(permitted);
        } catch (HttpClientErrorException denied) {
            throw new ApplicationFailure(
                AlertFailure.WORKSPACE_ACTION_DENIED,
                "Current workspace capability unavailable"
            );
        } catch (RestClientException | IllegalArgumentException unavailable) {
            throw new ApplicationFailure(
                AlertFailure.RESOURCE_AUTHORITY_UNAVAILABLE,
                "Resource authority unavailable"
            );
        }
    }
}
