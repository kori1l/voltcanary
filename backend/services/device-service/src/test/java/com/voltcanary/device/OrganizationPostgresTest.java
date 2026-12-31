package com.voltcanary.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.events.device.DataSourceProtocol;
import com.voltcanary.common.events.device.DataSourceType;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.security.OrganizationCapability;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.security.WorkspaceAuthorization.Membership;
import com.voltcanary.common.security.WorkspaceRole;
import com.voltcanary.common.web.OrganizationAudit;
import com.voltcanary.device.domain.AccountOwnership;
import com.voltcanary.device.dto.DataSourceRequest;
import com.voltcanary.device.dto.DeviceRequest;
import com.voltcanary.device.dto.LocationRequest;
import com.voltcanary.device.repository.AccountRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.security.DeviceActorRole;
import com.voltcanary.device.service.AccountService;
import com.voltcanary.device.service.DataSourceService;
import com.voltcanary.device.service.DeviceReads;
import com.voltcanary.device.service.DeviceService;
import com.voltcanary.device.service.LocationService;
import com.voltcanary.device.workspace.CurrentWorkspaceMembership;
import com.voltcanary.device.workspace.OrganizationAccounts;
import com.voltcanary.device.workspace.OrganizationPermissions;
import com.voltcanary.device.workspace.OrganizationUnitRepository.Unit;
import com.voltcanary.device.workspace.OrganizationUnits;
import com.voltcanary.device.workspace.OrganizationUnits.Edit;
import com.voltcanary.device.workspace.ResourceGrantRepository.Grant;
import com.voltcanary.device.workspace.ResourceScopeKind;
import com.voltcanary.device.workspace.ResourceSubjectKind;
import com.voltcanary.device.workspace.SupportDelegation;
import com.voltcanary.device.workspace.WorkspaceResourceAccess;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Tag("docker")
@Testcontainers
@SpringBootTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
class OrganizationPostgresTest {

    private static final long MEMBERSHIP_VERSION = 1L;
    private static final int RACE_PARTIES = 2;
    private static final long START_TIMEOUT_SECONDS = 10L;
    private static final String BEFORE_ORGANIZATIONS = "043";
    private static final String UPGRADE_SCHEMA = "populated";

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.flyway.enabled", () -> "true");
    }

    @Autowired
    OrganizationAccounts organizations;

    @Autowired
    SupportDelegation support;

    @Autowired
    OrganizationAudit audit;

    @Test
    void supportRequiresCurrentApprovalAndExpiryDenialsAreDurable() {
        member(north, WorkspaceRole.OWNER);
        UUID account = organizations.provision(actor, north, "North", true).accountId();
        String email = "operator@example.invalid";
        lifecycle.syncUser(actor, email, AccountStatus.ACTIVE);
        permissions.replace(actor, north, actor, Set.of(OrganizationCapability.EQUIPMENT), true);
        var editor = new AuthenticatedUser(
            actor,
            email,
            DeviceActorRole.USER,
            north,
            OrganizationCapability.EQUIPMENT
        );
        var fridge = new DeviceRequest(null, "Cold store", "FRIDGE", null, null, null);
        UUID device = devices.create(editor, fridge).id();
        UUID other = devices
            .create(editor, new DeviceRequest(null, "Other", "FRIDGE", null, null, null))
            .id();
        var helper = new AuthenticatedUser(
            UUID.randomUUID(),
            "support@example.invalid",
            DeviceActorRole.SUPPORT
        );
        when(memberships.activeSupport(helper.id())).thenReturn(true);
        var action = ResourceAction.DEVICE_READ;
        Runnable read = () -> support.read(helper, north, device, action);
        assertThatThrownBy(read::run).isInstanceOf(ApplicationFailure.class);
        var request = new SupportDelegation.Request(
            helper.id(),
            device,
            action,
            "private ticket",
            Instant.now().plus(Duration.ofHours(1)),
            true
        );
        var grant = support.approve(actor, north, request);
        assertThat(support.read(helper, north, device, action).deviceId()).isEqualTo(device);
        assertThatThrownBy(() -> support.read(helper, north, other, action)).isInstanceOf(
            ApplicationFailure.class
        );
        assertThatThrownBy(() ->
            support.read(helper, north, device, ResourceAction.TELEMETRY_READ)
        ).isInstanceOf(ApplicationFailure.class);
        support.revoke(actor, north, grant.id());
        assertThatThrownBy(read::run).isInstanceOf(ApplicationFailure.class);
        var expiring = support.approve(actor, north, request);
        jdbc.update(
            """
            UPDATE organization_support_access SET approved_at=now()-interval '2 hours',
                expires_at=now()-interval '1 hour' WHERE id=?
            """,
            expiring.id()
        );
        assertThatThrownBy(read::run).isInstanceOf(ApplicationFailure.class);
        assertThat(audit.recent(south, account)).isEmpty();
        var entries = audit.recent(north, account);
        assertThat(entries.getFirst().action()).isEqualTo(OrganizationAudit.Action.SUPPORT_DENIED);
        assertThat(entries.toString()).doesNotContain("private ticket", email);
    }

    @Autowired
    OrganizationPermissions permissions;

    @Autowired
    WorkspaceResourceAccess access;

    @Autowired
    DeviceService devices;

    @Autowired
    DeviceReads deviceReads;

    @Autowired
    DataSourceService sources;

    @Autowired
    LocationService locations;

    @Autowired
    OrganizationUnits units;

    @Autowired
    AccountService lifecycle;

    @Autowired
    AccountRepository accounts;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoBean
    CurrentWorkspaceMembership memberships;

    private final UUID actor = UUID.randomUUID();
    private final UUID north = UUID.randomUUID();
    private final UUID south = UUID.randomUUID();

    private void member(UUID workspace, WorkspaceRole role) {
        when(memberships.require(workspace, actor)).thenReturn(
            new Membership(workspace, actor, role, MEMBERSHIP_VERSION, List.of())
        );
    }

    @Test
    void upgradePreservesPrivateOwnershipAndExistingConsent() {
        var configuration = Flyway.configure()
            .locations("classpath:db/migration", "classpath:db/platform/postgresql")
            .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
            .schemas(UPGRADE_SCHEMA);
        configuration.target(BEFORE_ORGANIZATIONS).load().migrate();
        UUID account = UUID.randomUUID();
        jdbc.update(
            "INSERT INTO populated.accounts(id,user_id,name,created_at,updated_at) VALUES (?,?,?,now(),now())",
            account,
            actor,
            "Private"
        );
        jdbc.update(
            "INSERT INTO populated.workspace_resource_accounts(workspace_id,account_id,consented_by) VALUES (?,?,?)",
            north,
            account,
            actor
        );
        Flyway.configure()
            .locations("classpath:db/migration", "classpath:db/platform/postgresql")
            .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
            .schemas(UPGRADE_SCHEMA)
            .load()
            .migrate();
        assertThat(
            jdbc.queryForObject(
                """
                SELECT user_id FROM populated.accounts a
                JOIN populated.workspace_resource_accounts w ON a.id=w.account_id
                WHERE a.id=? AND w.workspace_id=? AND w.active AND a.organization_workspace_id IS NULL
                """,
                UUID.class,
                account,
                north
            )
        ).isEqualTo(actor);
        assertThatThrownBy(() ->
            jdbc.update(
                "UPDATE populated.accounts SET organization_workspace_id=? WHERE id=?",
                north,
                account
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void concurrentProvisioningConvergesAndOutlivesPersonalDeletion() throws Exception {
        member(north, WorkspaceRole.MANAGER);
        assertThatThrownBy(() ->
            organizations.provision(actor, north, "North", true)
        ).isInstanceOfSatisfying(ApplicationFailure.class, failure ->
            assertThat(failure.kind()).isEqualTo(FailureKind.FORBIDDEN)
        );
        member(north, WorkspaceRole.OWNER);
        assertThatThrownBy(() ->
            organizations.provision(actor, north, "North", false)
        ).isInstanceOf(ApplicationFailure.class);
        var barrier = new CyclicBarrier(RACE_PARTIES);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            Callable<OrganizationAccounts.Binding> create = () -> {
                barrier.await(START_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                return organizations.provision(actor, north, "North", true);
            };
            var first = pool.submit(create);
            var second = pool.submit(create);
            assertThat(first.get()).isEqualTo(second.get());
        }
        var binding = organizations.provision(actor, north, "North", true);
        assertThat(binding.ownership()).isEqualTo(AccountOwnership.ORGANIZATION);
        assertThatThrownBy(() ->
            organizations.provision(actor, north, "Changed", true)
        ).isInstanceOfSatisfying(ApplicationFailure.class, failure ->
            assertThat(failure.kind()).isEqualTo(FailureKind.CONFLICT)
        );
        assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM workspace_resource_audit WHERE workspace_id=?",
                Long.class,
                north
            )
        ).isOne();
        lifecycle.syncUser(actor, "installer@example.invalid", AccountStatus.DELETED);
        var account = accounts.findById(binding.accountId()).orElseThrow();
        assertThat(account.getUserId()).isNull();
        assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        UUID successor = UUID.randomUUID();
        when(memberships.require(north, successor)).thenReturn(
            new Membership(north, successor, WorkspaceRole.OWNER, MEMBERSHIP_VERSION, List.of())
        );
        assertThat(organizations.current(successor, north).accountId()).isEqualTo(
            binding.accountId()
        );
    }

    @Test
    void roomMoveRetainsDeviceAndSourceButOnlyIndependentTeamGrantSurvives() {
        member(north, WorkspaceRole.OWNER);
        var owner = memberships.require(north, actor);
        when(memberships.manager(north, actor)).thenReturn(owner);
        UUID account = organizations.provision(actor, north, "North", true).accountId();
        String email = "operator@example.invalid";
        lifecycle.syncUser(actor, email, AccountStatus.ACTIVE);
        var editor = new AuthenticatedUser(
            actor,
            email,
            DeviceActorRole.USER,
            north,
            OrganizationCapability.EQUIPMENT
        );
        var installer = new AuthenticatedUser(
            actor,
            email,
            DeviceActorRole.USER,
            north,
            OrganizationCapability.SOURCES
        );
        assertThatThrownBy(() -> deviceReads.list(editor)).isInstanceOf(ApplicationFailure.class);
        permissions.replace(actor, north, actor, Set.of(OrganizationCapability.EQUIPMENT), true);
        UUID oldRoom = locations
            .create(editor, new LocationRequest(null, "A", null, null, null, null, null, List.of()))
            .id();
        UUID newRoom = locations
            .create(editor, new LocationRequest(null, "B", null, null, null, null, null, List.of()))
            .id();
        var fridge = new DeviceRequest(oldRoom, "Cold store", "FRIDGE", null, null, null);
        UUID device = devices.create(editor, fridge).id();
        var request = new DataSourceRequest(
            DataSourceType.SMART_PLUG,
            DataSourceProtocol.REST,
            "north-" + device
        );
        assertThatThrownBy(() -> sources.create(installer, device, request)).isInstanceOf(
            ApplicationFailure.class
        );
        permissions.replace(
            actor,
            north,
            actor,
            Set.of(OrganizationCapability.EQUIPMENT, OrganizationCapability.SOURCES),
            true
        );
        UUID source = sources.create(installer, device, request).id();
        assertThat(
            deviceReads.list(new AuthenticatedUser(actor, email, DeviceActorRole.USER))
        ).isEmpty();
        UUID technician = UUID.randomUUID();
        UUID team = UUID.randomUUID();
        lifecycle.syncUser(technician, "tech@example.invalid", AccountStatus.ACTIVE);
        when(memberships.require(north, technician)).thenReturn(
            new Membership(
                north,
                technician,
                WorkspaceRole.MEMBER,
                MEMBERSHIP_VERSION,
                List.of(team)
            )
        );
        when(memberships.teamExists(north, team)).thenReturn(true);
        access.save(
            actor,
            north,
            new Grant(
                null,
                account,
                technician,
                ResourceSubjectKind.USER,
                ResourceAction.DEVICE_READ,
                ResourceScopeKind.LOCATION,
                oldRoom
            ),
            true
        );
        access.save(
            actor,
            north,
            new Grant(
                null,
                account,
                team,
                ResourceSubjectKind.TEAM,
                ResourceAction.TELEMETRY_READ,
                ResourceScopeKind.DEVICE,
                device
            ),
            true
        );
        var before = access.resolve(north, account, technician, ResourceAction.DEVICE_READ);
        assertThat(before.deviceIds()).containsExactly(device);
        devices.update(
            editor,
            device,
            new DeviceRequest(newRoom, fridge.name(), fridge.type(), null, null, null)
        );
        var after = access.resolve(north, account, technician, ResourceAction.DEVICE_READ);
        assertThat(after.deviceIds()).isEmpty();
        assertThat(after.fingerprint()).isNotEqualTo(before.fingerprint());
        assertThat(
            access.resolve(north, account, technician, ResourceAction.TELEMETRY_READ).deviceIds()
        ).containsExactly(device);
        assertThat(sources.get(installer, device, source).deviceId()).isEqualTo(device);
        assertThat(deviceReads.get(editor, device).locationId()).isEqualTo(newRoom);
        permissions.replace(actor, north, actor, Set.of(), true);
        assertThatThrownBy(() -> deviceReads.get(editor, device)).isInstanceOf(
            ApplicationFailure.class
        );
    }

    private Unit create(UUID workspace, String name, UUID parent) {
        return units.save(actor, workspace, null, new Edit(name, parent, null, null));
    }

    @Test
    void hierarchyRejectsCyclesForeignParentsAndUnresolvedChildren() {
        member(north, WorkspaceRole.OWNER);
        member(south, WorkspaceRole.OWNER);
        organizations.provision(actor, north, "North", true);
        organizations.provision(actor, south, "South", true);
        Unit root = create(north, "Operations", null);
        Unit child = create(north, "Maintenance", root.id());
        Unit leaf = create(north, "Field", child.id());
        assertThatThrownBy(() -> create(south, "Foreign", root.id())).isInstanceOf(
            ApplicationFailure.class
        );
        assertThatThrownBy(() ->
            units.save(
                actor,
                north,
                root.id(),
                new Edit(root.name(), leaf.id(), null, root.revision())
            )
        ).isInstanceOf(ApplicationFailure.class);
        assertThatThrownBy(() ->
            units.delete(actor, north, child.id(), child.revision())
        ).isInstanceOf(ApplicationFailure.class);
        assertThat(units.list(actor, south)).isEmpty();
        assertThat(units.list(actor, north)).containsExactlyInAnyOrder(root, child, leaf);
        units.delete(actor, north, leaf.id(), leaf.revision());
        assertThat(units.list(actor, north)).containsExactlyInAnyOrder(root, child);
    }

    @Test
    void concurrentOppositeMovesCannotCreateACycle() throws Exception {
        member(north, WorkspaceRole.OWNER);
        organizations.provision(actor, north, "North", true);
        Unit a = create(north, "Operations", null);
        Unit b = create(north, "Maintenance", null);
        var barrier = new CyclicBarrier(RACE_PARTIES);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = pool.submit(() -> move(barrier, a, b));
            var second = pool.submit(() -> move(barrier, b, a));
            assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(
                HttpStatus.OK,
                HttpStatus.CONFLICT
            );
        }
        assertThat(units.list(actor, north))
            .filteredOn(unit -> unit.parentId() == null)
            .hasSize(1);
    }

    private HttpStatus move(CyclicBarrier barrier, Unit unit, Unit parent) throws Exception {
        barrier.await(START_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        try {
            units.save(
                actor,
                north,
                unit.id(),
                new Edit(unit.name(), parent.id(), null, unit.revision())
            );
            return HttpStatus.OK;
        } catch (ApplicationFailure failure) {
            assertThat(failure.kind()).isEqualTo(FailureKind.CONFLICT);
            return HttpStatus.CONFLICT;
        }
    }
}
