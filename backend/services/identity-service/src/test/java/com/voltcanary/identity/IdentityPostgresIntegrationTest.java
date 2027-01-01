package com.voltcanary.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.security.WorkspaceRole;
import com.voltcanary.identity.dto.RegisterResponse;
import com.voltcanary.identity.workspace.WorkspaceAdministration;
import com.voltcanary.identity.workspace.WorkspaceMemberStatus;
import com.voltcanary.identity.workspace.WorkspaceMembership.MemberRequest;
import com.voltcanary.identity.workspace.WorkspaceMembership.TeamRequest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Tag("docker")
@Testcontainers
@AutoConfigureTestRestTemplate
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = { "spring.jpa.hibernate.ddl-auto=validate", "spring.jpa.open-in-view=false" }
)
@org.junit.jupiter.api.Tag("docker")
class IdentityPostgresIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.flyway.enabled", () -> "true");
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private WorkspaceAdministration workspaces;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID registerWorkspaceActor() {
        var response = restTemplate.postForEntity(
            "/auth/register",
            Map.of(
                "email",
                "workspace-" + UUID.randomUUID() + "@example.test",
                "password",
                "Password123!"
            ),
            RegisterResponse.class
        );
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody().userId();
    }

    @Test
    void onlyReviewedTransferReplacesOwnerAndRevokesThePreviousMembership() {
        UUID installer = registerWorkspaceActor();
        UUID successor = registerWorkspaceActor();
        UUID workspace = workspaces.create(installer, "North").id();
        workspaces.saveMember(
            installer,
            workspace,
            new MemberRequest(successor, WorkspaceRole.MANAGER, true)
        );
        var before = workspaces.snapshot(installer, workspace);
        assertThatThrownBy(() -> workspaces.remove(installer, workspace, installer))
            .isInstanceOfSatisfying(ApplicationFailure.class, error ->
                assertThat(error.kind()).isEqualTo(FailureKind.CONFLICT)
            );
        assertThatThrownBy(() -> workspaces.transfer(installer, workspace, successor, false))
            .isInstanceOfSatisfying(ApplicationFailure.class, error ->
                assertThat(error.kind()).isEqualTo(FailureKind.FORBIDDEN)
            );
        assertThat(workspaces.snapshot(installer, workspace)).isEqualTo(before);

        workspaces.transfer(installer, workspace, successor, true);
        var after = workspaces.snapshot(successor, workspace);
        assertThat(after.role()).isEqualTo(WorkspaceRole.OWNER);
        assertThat(after.version()).isGreaterThan(before.version());
        assertThat(workspaces.list(successor)).singleElement().satisfies(value ->
            assertThat(value.ownerUserId()).isEqualTo(successor)
        );
        assertThatThrownBy(() -> workspaces.snapshot(installer, workspace))
            .isInstanceOfSatisfying(ApplicationFailure.class, error ->
                assertThat(error.kind()).isEqualTo(FailureKind.FORBIDDEN)
            );
    }

    @Test
    void workspaceRolesAndRemovalRoundTripThroughTheRealOwnerRepository() {
        UUID owner = registerWorkspaceActor();
        UUID member = registerWorkspaceActor();
        var workspace = workspaces.create(owner, "Maintenance operators");
        workspaces.saveMember(
            owner,
            workspace.id(),
            new MemberRequest(member, WorkspaceRole.MANAGER, true)
        );
        var team = workspaces.addTeam(
            owner,
            workspace.id(),
            new TeamRequest("Inspectors", List.of(member), true)
        );

        assertThat(workspaces.snapshot(member, workspace.id()).role()).isEqualTo(
            WorkspaceRole.MANAGER
        );
        assertThat(
            jdbc.queryForObject(
                "SELECT role FROM workspace_members WHERE workspace_id=? AND user_id=?",
                String.class,
                workspace.id(),
                member
            )
        ).isEqualTo("MANAGER");
        assertThat(workspaces.teams(owner, workspace.id())).anySatisfy(value -> {
            assertThat(value.id()).isEqualTo(team);
            assertThat(value.userIds()).containsExactly(member);
        });

        workspaces.remove(owner, workspace.id(), member);

        assertThat(workspaces.members(owner, workspace.id())).anySatisfy(value -> {
            assertThat(value.userId()).isEqualTo(member);
            assertThat(value.status()).isEqualTo(WorkspaceMemberStatus.REMOVED);
        });
        assertThat(
            jdbc.queryForObject(
                "SELECT status FROM workspace_members WHERE workspace_id=? AND user_id=?",
                String.class,
                workspace.id(),
                member
            )
        ).isEqualTo("REMOVED");
        assertThat(workspaces.teams(owner, workspace.id())).anySatisfy(value -> {
            assertThat(value.id()).isEqualTo(team);
            assertThat(value.userIds()).isEmpty();
        });
        assertThat(workspaces.audit(owner, workspace.id())).anySatisfy(value ->
            assertThat(value.get("action")).isEqualTo("MEMBER_REMOVED")
        );
    }

    @Test
    void registerPersistsUserInPostgres() {
        ResponseEntity<RegisterResponse> response = restTemplate.postForEntity(
            "/auth/register",
            Map.of("email", "postgres-user@example.com", "password", "Password123!"),
            RegisterResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().email()).isEqualTo("postgres-user@example.com");
    }
}
