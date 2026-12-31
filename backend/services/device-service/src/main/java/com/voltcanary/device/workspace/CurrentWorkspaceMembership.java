package com.voltcanary.device.workspace;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.security.WorkspaceAuthorization.Membership;
import com.voltcanary.common.web.WorkspaceMembershipResponse;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.settings.InternalServiceProperties;
import com.voltcanary.device.settings.WorkspaceIdentityProperties;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class CurrentWorkspaceMembership {

    private final RestClient client;
    private final String token;

    public CurrentWorkspaceMembership(
        RestClient.Builder builder,
        WorkspaceIdentityProperties properties,
        InternalServiceProperties internal
    ) {
        client = builder.baseUrl(properties.getBaseUrl()).build();
        token = internal.getServiceToken();
    }

    public Membership require(UUID workspace, UUID user) {
        try {
            WorkspaceMembershipResponse result = client
                .get()
                .uri("/internal/workspaces/{workspace}/membership?userId={user}", workspace, user)
                .header("X-Internal-Service-Token", token)
                .retrieve()
                .body(WorkspaceMembershipResponse.class);
            if (
                result == null ||
                !workspace.equals(result.workspaceId()) ||
                !user.equals(result.userId())
            ) {
                throw DeviceFailure.WORKSPACE_MEMBERSHIP_REQUIRED.because(
                    "Active workspace membership required"
                );
            }
            return result.membership();
        } catch (HttpClientErrorException denied) {
            throw DeviceFailure.WORKSPACE_MEMBERSHIP_REQUIRED.because(
                "Active workspace membership required"
            );
        } catch (RestClientException unavailable) {
            throw DeviceFailure.IDENTITY_AUTHORITY_UNAVAILABLE.because(
                "Membership authority unavailable"
            );
        }
    }

    public Membership manager(UUID workspace, UUID user) {
        Membership member = require(workspace, user);
        if (!member.role().canManage()) {
            throw DeviceFailure.WORKSPACE_MANAGER_REQUIRED.because("Workspace manager required");
        }
        return member;
    }

    public boolean activeSupport(UUID user) {
        try {
            return Boolean.TRUE.equals(
                client
                    .get()
                    .uri("/internal/support/{user}", user)
                    .header("X-Internal-Service-Token", token)
                    .retrieve()
                    .body(Boolean.class)
            );
        } catch (RestClientException unavailable) {
            throw DeviceFailure.IDENTITY_AUTHORITY_UNAVAILABLE.because(
                "Support authority unavailable"
            );
        }
    }

    public boolean teamExists(UUID workspace, UUID team) {
        try {
            var result = client
                .get()
                .uri("/internal/workspaces/{workspace}/teams/{team}", workspace, team)
                .header("X-Internal-Service-Token", token)
                .retrieve()
                .body(JsonNode.class);
            return result != null && result.path("exists").asBoolean(false);
        } catch (RestClientException unavailable) {
            throw DeviceFailure.IDENTITY_AUTHORITY_UNAVAILABLE.because(
                "Team authority unavailable"
            );
        }
    }
}
