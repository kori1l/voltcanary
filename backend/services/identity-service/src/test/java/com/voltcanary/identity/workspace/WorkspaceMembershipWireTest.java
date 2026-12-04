package com.voltcanary.identity.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.security.WorkspaceRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WorkspaceMembershipWireTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void supportedRoleRetainsItsPublicWireRepresentation() throws Exception {
        var request = mapper.readValue(
            "{\"userId\":\"bb48489b-668f-453b-899d-b6a94f09db76\",\"role\":\"MANAGER\",\"reviewed\":true}",
            WorkspaceMembership.MemberRequest.class
        );
        assertThat(request.role()).isEqualTo(WorkspaceRole.MANAGER);
        assertThat(
            mapper.readTree(mapper.writeValueAsBytes(request)).path("role").asText()
        ).isEqualTo("MANAGER");
    }

    @Test
    void anUnrecognizedRoleCannotReachMembershipAdministration() {
        assertThatThrownBy(() ->
            mapper.readValue(
                "{\"userId\":\"bb48489b-668f-453b-899d-b6a94f09db76\",\"role\":\"SUPERUSER\",\"reviewed\":true}",
                WorkspaceMembership.MemberRequest.class
            )
        ).isInstanceOf(JsonMappingException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "1", "2", "true", "1.0", "\"0\"", "\"manager\"" })
    void roleNamesCannotBeReplacedByOrdinalsOrCoercedScalars(String role) {
        assertThatThrownBy(() ->
            mapper.readValue(
                "{\"userId\":\"bb48489b-668f-453b-899d-b6a94f09db76\",\"role\":" +
                    role +
                    ",\"reviewed\":true}",
                WorkspaceMembership.MemberRequest.class
            )
        ).isInstanceOf(JsonMappingException.class);
    }
}
