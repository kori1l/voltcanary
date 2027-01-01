package com.voltcanary.dashboard.sharing;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.security.WorkspaceAuthorization.Decision;
import com.voltcanary.common.security.WorkspaceAuthorization.Membership;
import com.voltcanary.common.web.ResourceAccessDecisionResponse;
import com.voltcanary.common.web.WorkspaceMembershipResponse;
import com.voltcanary.dashboard.config.DashboardReadProperties;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class DashboardWorkspaceAuthority {

    private final RestClient client;
    private final String token;

    public DashboardWorkspaceAuthority(
        RestClient.Builder builder,
        DashboardReadProperties properties
    ) {
        client = builder.baseUrl(properties.deviceBaseUrl().toString()).build();
        token = properties.internalServiceToken();
    }

    public Membership member(UUID workspace, UUID user) {
        try {
            WorkspaceMembershipResponse result = client
                .get()
                .uri("/internal/workspaces/{w}/membership?userId={u}", workspace, user)
                .header("X-Internal-Service-Token", token)
                .retrieve()
                .body(WorkspaceMembershipResponse.class);
            if (
                result == null ||
                !workspace.equals(result.workspaceId()) ||
                !user.equals(result.userId())
            ) {
                throw new DashboardFailure(
                    DashboardFailureCode.NO_ACCESS,
                    "Current workspace membership unavailable"
                );
            }
            return result.membership();
        } catch (HttpClientErrorException denied) {
            throw new DashboardFailure(
                DashboardFailureCode.NO_ACCESS,
                "Current workspace membership unavailable"
            );
        } catch (RestClientException unavailable) {
            throw new DashboardFailure(
                DashboardFailureCode.DEPENDENCY_UNAVAILABLE,
                "Workspace authority unavailable"
            );
        }
    }

    public boolean team(UUID workspace, UUID team) {
        try {
            var result = client
                .get()
                .uri("/internal/workspaces/{w}/teams/{t}", workspace, team)
                .header("X-Internal-Service-Token", token)
                .retrieve()
                .body(JsonNode.class);
            return result != null && result.path("exists").asBoolean(false);
        } catch (RestClientException unavailable) {
            throw new DashboardFailure(
                DashboardFailureCode.DEPENDENCY_UNAVAILABLE,
                "Workspace team authority unavailable"
            );
        }
    }

    public Decision resources(UUID workspace, UUID account, UUID user, ResourceAction action) {
        try {
            ResourceAccessDecisionResponse result = client
                .get()
                .uri(
                    "/internal/workspaces/{w}/resource-access?accountId={a}&userId={u}&action={action}",
                    workspace,
                    account,
                    user,
                    action.wireValue()
                )
                .header("X-Internal-Service-Token", token)
                .retrieve()
                .body(ResourceAccessDecisionResponse.class);
            if (
                result == null ||
                !workspace.equals(result.workspaceId()) ||
                !account.equals(result.accountId()) ||
                !user.equals(result.userId()) ||
                !action.equals(result.action())
            ) {
                throw new DashboardFailure(
                    DashboardFailureCode.NO_ACCESS,
                    "Current resource capability unavailable"
                );
            }
            return result.decision();
        } catch (HttpClientErrorException denied) {
            throw new DashboardFailure(
                DashboardFailureCode.NO_ACCESS,
                "Current resource capability unavailable"
            );
        } catch (RestClientException unavailable) {
            throw new DashboardFailure(
                DashboardFailureCode.DEPENDENCY_UNAVAILABLE,
                "Resource authority unavailable"
            );
        }
    }
}
