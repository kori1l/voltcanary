package com.voltcanary.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.security.WorkspaceRole;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WorkspaceMembershipResponseTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final UUID workspace = UUID.fromString("bb48489b-668f-453b-899d-b6a94f09db76");
    private final UUID user = UUID.fromString("ab48489b-668f-453b-899d-b6a94f09db76");

    private String snapshot(String role) {
        return (
            "{\"workspaceId\":\"" +
            workspace +
            "\",\"userId\":\"" +
            user +
            "\",\"role\":" +
            role +
            ",\"version\":7,\"teamIds\":[]}"
        );
    }

    @Test
    void membershipKeepsAuthorityScopeAndManagerPermission() throws Exception {
        var member = mapper
            .readValue(snapshot("\"MANAGER\""), WorkspaceMembershipResponse.class)
            .membership();
        assertThat(member.workspaceId()).isEqualTo(workspace);
        assertThat(member.userId()).isEqualTo(user);
        assertThat(member.role()).isEqualTo(WorkspaceRole.MANAGER);
        assertThat(member.role().canManage()).isTrue();
        assertThat(
            mapper.readTree(mapper.writeValueAsBytes(member)).path("role").asText()
        ).isEqualTo("MANAGER");
        var ordinary = mapper
            .readValue(snapshot("\"MEMBER\""), WorkspaceMembershipResponse.class)
            .membership();
        assertThat(ordinary.role().canManage()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "0",
            "1",
            "2",
            "true",
            "1.0",
            "\"0\"",
            "\"manager\"",
            "\"ADMIN\"",
            "\"SUPPORT\"",
            "\"VCL_WORKER\"",
            "null",
        }
    )
    void malformedOrForeignRolesCannotBecomeAuthorizationSnapshots(String role) {
        assertThatThrownBy(() ->
            mapper.readValue(snapshot(role), WorkspaceMembershipResponse.class).membership()
        ).isInstanceOfAny(
            com.fasterxml.jackson.databind.JsonMappingException.class,
            NullPointerException.class
        );
    }
}
