package com.voltcanary.identity.workspace;

import static com.voltcanary.common.test.SqlStatementCounter.statementsOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.identity.UserStatus;
import com.voltcanary.common.security.UserRole;
import com.voltcanary.common.security.WorkspaceRole;
import com.voltcanary.common.test.SqlStatementCounter;
import com.voltcanary.identity.domain.IdentityFailure;
import com.voltcanary.identity.domain.User;
import com.voltcanary.identity.repository.UserRepository;
import com.voltcanary.identity.workspace.WorkspaceMembership.Team;
import com.voltcanary.identity.workspace.WorkspaceMembership.TeamRequest;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/** The number of statements must not follow the number of members or teams. */
@SpringBootTest(
    properties = {
        "spring.datasource.url=jdbc:h2:mem:workspace-batch;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=validate",
        "app.kafka.publish-enabled=false",
    }
)
@Import(SqlStatementCounter.class)
class WorkspaceBatchTest {

    private static final int MANY = 5;

    @Autowired
    WorkspaceAdministration workspaces;

    @Autowired
    UserRepository users;

    @Autowired
    JdbcTemplate jdbc;

    private UUID owner;
    private UUID workspace;

    @BeforeEach
    void createWorkspace() {
        owner = user(UserStatus.ACTIVE);
        workspace = UUID.randomUUID();
        jdbc.update(
            "INSERT INTO workspaces(id,name,owner_user_id) VALUES (?,?,?)",
            workspace,
            "North",
            owner
        );
        join(owner, WorkspaceRole.OWNER);
    }

    @Test
    void addsATeamWithTheStatementsForOneMember() throws Exception {
        List<UUID> members = Stream.generate(this::member).limit(MANY).toList();

        var one = statementsOf(() -> addTeam("One", members.subList(0, 1)));
        var many = statementsOf(() -> addTeam("Many", members));

        assertThat(many).hasSameSizeAs(one).isNotEmpty();
        assertThat(workspaces.teams(owner, workspace))
            .filteredOn(team -> team.name().equals("Many"))
            .singleElement()
            .satisfies(team ->
                assertThat(team.userIds()).containsExactlyInAnyOrderElementsOf(members)
            );
    }

    @Test
    void readsAllTeamsTogether() throws Exception {
        List<UUID> members = List.of(member());
        addTeam("First", members);
        var one = statementsOf(() -> workspaces.teams(owner, workspace));
        for (int index = 1; index < MANY; index++) {
            addTeam("Further " + index, members);
        }
        addTeam("Empty", List.of());

        var many = statementsOf(() ->
            assertThat(workspaces.teams(owner, workspace))
                .hasSize(MANY + 1)
                .filteredOn(team -> team.userIds().isEmpty())
                .extracting(Team::name)
                .containsExactly("Empty")
        );

        assertThat(many).hasSameSizeAs(one);
    }

    @Test
    void refusesATeamWithOneUnavailableUser() {
        UUID disabled = user(UserStatus.DISABLED);
        join(disabled, WorkspaceRole.MEMBER);
        for (UUID unavailable : List.of(disabled, user(UserStatus.ACTIVE), UUID.randomUUID())) {
            assertThatThrownBy(() ->
                addTeam("Mixed", List.of(member(), unavailable))
            ).isInstanceOfSatisfying(ApplicationFailure.class, failure ->
                assertThat(failure.code()).isEqualTo(IdentityFailure.WORKSPACE_ACCESS_DENIED)
            );
        }
        assertThat(workspaces.teams(owner, workspace)).isEmpty();
    }

    private void addTeam(String name, List<UUID> members) {
        workspaces.addTeam(owner, workspace, new TeamRequest(name, members, true));
    }

    private UUID member() {
        UUID id = user(UserStatus.ACTIVE);
        join(id, WorkspaceRole.MEMBER);
        return id;
    }

    private void join(UUID user, WorkspaceRole role) {
        jdbc.update(
            "INSERT INTO workspace_members(workspace_id,user_id,role,status) VALUES (?,?,?,?)",
            workspace,
            user,
            role.name(),
            WorkspaceMemberStatus.ACTIVE.name()
        );
    }

    private UUID user(UserStatus status) {
        var user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail(user.getId() + "@example.test");
        user.setPasswordHash("unused");
        user.setRole(UserRole.USER);
        user.setStatus(status);
        user.setCreatedAt(Instant.now());
        user.setUpdatedAt(Instant.now());
        return users.save(user).getId();
    }
}
