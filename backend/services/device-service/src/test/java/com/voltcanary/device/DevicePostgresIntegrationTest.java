package com.voltcanary.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.voltcanary.common.business.EnergyMeterDefinition;
import com.voltcanary.common.business.dashboard.DashboardScopeMode;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.security.WorkspaceAuthorization.Membership;
import com.voltcanary.common.security.WorkspaceRole;
import com.voltcanary.common.test.IsolatedTestEnvironment;
import com.voltcanary.device.dto.AccountResponse;
import com.voltcanary.device.dto.DashboardScopeResponse;
import com.voltcanary.device.dto.DeviceResponse;
import com.voltcanary.device.dto.MaintenanceOperationResponse;
import com.voltcanary.device.security.DeviceActorRole;
import com.voltcanary.device.service.DeviceStatusTransitions;
import com.voltcanary.device.service.InternalSourceReads;
import com.voltcanary.device.workspace.CurrentWorkspaceMembership;
import com.voltcanary.device.workspace.ResourceGrantRepository.Grant;
import com.voltcanary.device.workspace.ResourceScopeKind;
import com.voltcanary.device.workspace.ResourceSubjectKind;
import com.voltcanary.device.workspace.WorkspaceResourceAccess;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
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
    properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.open-in-view=false",
        "app.kafka.publish-enabled=true",
    }
)
@org.junit.jupiter.api.Tag("docker")
class DevicePostgresIntegrationTest extends SignedUserTest {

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
    private JdbcTemplate jdbc;

    @Autowired
    private com.voltcanary.device.repository.DashboardMaintenanceRepository dashboardMaintenance;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private com.voltcanary.device.event.DeviceOutboxPublisher outboxDispatcher;

    @Autowired
    private com.voltcanary.device.service.AccountService accounts;

    @Autowired
    private com.voltcanary.device.service.DataSourceService sources;

    @Autowired
    private com.voltcanary.device.service.InternalSourceReads internalSources;

    @Autowired
    private com.voltcanary.device.service.DeviceService devices;

    @Autowired
    private com.voltcanary.device.service.DeviceStatusTransitions transitions;

    @Autowired
    private org.springframework.transaction.PlatformTransactionManager transactions;

    @Autowired
    private com.voltcanary.device.service.SourceRuntimeReconciliation runtimeReconciliation;

    @Autowired
    private WorkspaceResourceAccess access;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private CurrentWorkspaceMembership memberships;

    @Test
    void joiningPreservesOwnershipAndSharingRequiresConsentAndAnExplicitReadGrant() {
        UUID installer = UUID.randomUUID();
        UUID manager = UUID.randomUUID();
        UUID workspace = UUID.randomUUID();
        var headers = headersFor(installer, "installer@example.invalid");
        var created = restTemplate.exchange(
            "/devices",
            HttpMethod.POST,
            new HttpEntity<>(java.util.Map.of("name", "Private", "type", "FRIDGE"), headers),
            DeviceResponse.class
        );
        assertThat(created.getStatusCode().is2xxSuccessful()).isTrue();
        UUID device = created.getBody().id();
        UUID account = accounts.findByUserId(installer).orElseThrow().getId();
        String managerEmail = "manager@example.invalid";
        accounts.syncUser(manager, managerEmail, AccountStatus.ACTIVE);
        var query = new HttpEntity<>(
            java.util.Map.of("accountId", account, "mode", DashboardScopeMode.ALL),
            headersFor(manager, managerEmail)
        );
        String inventory = "/workspaces/" + workspace + "/devices/query";
        final long joinedVersion = 1L;
        for (UUID actor : List.of(installer, manager)) {
            var member = new Membership(
                workspace,
                actor,
                WorkspaceRole.MANAGER,
                joinedVersion,
                List.of()
            );
            when(memberships.require(workspace, actor)).thenReturn(member);
            when(memberships.manager(workspace, actor)).thenReturn(member);
        }
        assertThat(access.associations(manager, workspace)).isEmpty();
        assertThatThrownBy(() ->
            access.associate(manager, workspace, account, true, true)
        ).isInstanceOfSatisfying(ApplicationFailure.class, error ->
            assertThat(error.kind()).isEqualTo(FailureKind.FORBIDDEN)
        );
        assertThat(access.associations(manager, workspace)).isEmpty();
        var denied = restTemplate.postForEntity(inventory, query, String.class);
        assertThat(denied.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(denied.getBody()).doesNotContain(device.toString(), created.getBody().name());
        access.associate(installer, workspace, account, true, true);
        var empty = restTemplate.postForEntity(inventory, query, DashboardScopeResponse.class);
        assertThat(empty.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(empty.getBody().devices()).isEmpty();
        assertThat(empty.getBody().requestedCount()).isZero();
        var read = new Grant(
            null,
            account,
            manager,
            ResourceSubjectKind.USER,
            ResourceAction.DEVICE_READ,
            ResourceScopeKind.DEVICE,
            device
        );
        access.save(installer, workspace, read, true);
        var shared = restTemplate.postForEntity(inventory, query, DashboardScopeResponse.class);
        assertThat(shared.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(shared.getBody().devices())
            .extracting(DashboardScopeResponse.DeviceEntry::id)
            .containsExactly(device);
        assertThat(
            access.resolve(workspace, account, manager, ResourceAction.TELEMETRY_READ).deviceIds()
        ).isEmpty();
        var grants = access.list(installer, workspace, account);
        assertThat(grants).hasSize(1);
        access.revoke(installer, workspace, account, grants.getFirst().id());
        var revoked = restTemplate.postForEntity(inventory, query, DashboardScopeResponse.class);
        assertThat(revoked.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(revoked.getBody().devices()).isEmpty();
        assertThat(revoked.getBody().authorizationFingerprint()).isNotEqualTo(
            shared.getBody().authorizationFingerprint()
        );
        assertThat(accounts.findByUserId(installer).orElseThrow().getId()).isEqualTo(account);
        var personal = restTemplate.exchange(
            "/devices/" + device,
            HttpMethod.GET,
            new HttpEntity<>(headers),
            DeviceResponse.class
        );
        assertThat(personal.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(personal.getBody()).isEqualTo(created.getBody());
    }

    @Test
    void sourceOwnerAdmissionRefreshesAnAccountReadBeforeConcurrentDisable() throws Exception {
        var user = new com.voltcanary.device.security.AuthenticatedUser(
            UUID.randomUUID(),
            "owner-lock-race@example.invalid",
            DeviceActorRole.USER
        );
        accounts.currentAccount(user);
        var loaded = new java.util.concurrent.CountDownLatch(1);
        var proceed = new java.util.concurrent.CountDownLatch(1);
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var admission = pool.submit(() ->
                new org.springframework.transaction.support.TransactionTemplate(
                    transactions
                ).execute(status -> {
                    accounts.currentAccount(user);
                    loaded.countDown();
                    try {
                        if (
                            !proceed.await(30, java.util.concurrent.TimeUnit.SECONDS)
                        ) throw new IllegalStateException("Admission test timed out");
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(interrupted);
                    }
                    return accounts.lockActiveAccount(user);
                })
            );
            try {
                assertThat(loaded.await(30, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                accounts.syncUser(
                    user.id(),
                    user.email(),
                    com.voltcanary.common.events.identity.AccountStatus.DISABLED
                );
            } finally {
                proceed.countDown();
            }
            org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                admission.get(30, java.util.concurrent.TimeUnit.SECONDS)
            ).hasCauseInstanceOf(com.voltcanary.device.exception.AccountInactiveException.class);
        }
    }

    @Test
    void ownerLifecyclePublishesNewSourceRevisionsAndColdRecoveryUsesSameAuthority() throws Exception {
        var user = new com.voltcanary.device.security.AuthenticatedUser(
            UUID.randomUUID(),
            "source-lifecycle@example.invalid",
            DeviceActorRole.USER
        );
        var headers = headersFor(user.id(), user.email());
        var created = restTemplate.exchange(
            "/devices",
            HttpMethod.POST,
            new HttpEntity<>(java.util.Map.of("name", "Lifecycle", "type", "FRIDGE"), headers),
            DeviceResponse.class
        );
        assertThat(created.getStatusCode().is2xxSuccessful()).isTrue();
        UUID device = created.getBody().id();
        var source = sources.create(
            user,
            device,
            new com.voltcanary.device.dto.DataSourceRequest(
                com.voltcanary.common.events.device.DataSourceType.SMART_PLUG,
                com.voltcanary.common.events.device.DataSourceProtocol.REST,
                "lifecycle-" + UUID.randomUUID()
            )
        );
        long version = assertRuntime(source.id(), "ACTIVE", 0);

        accounts.syncUser(
            user.id(),
            user.email(),
            com.voltcanary.common.events.identity.AccountStatus.DISABLED
        );
        version = assertRuntime(source.id(), "DISABLED", version);
        int count = runtimeCount(source.id());
        accounts.syncUser(
            user.id(),
            user.email(),
            com.voltcanary.common.events.identity.AccountStatus.DISABLED
        );
        assertThat(runtimeCount(source.id())).isEqualTo(count);
        accounts.syncUser(
            user.id(),
            user.email(),
            com.voltcanary.common.events.identity.AccountStatus.ACTIVE
        );
        version = assertRuntime(source.id(), "ACTIVE", version);

        transitions.disable(user, device);
        version = assertRuntime(source.id(), "DISABLED", version);
        accounts.syncUser(
            user.id(),
            user.email(),
            com.voltcanary.common.events.identity.AccountStatus.DISABLED
        );
        accounts.syncUser(
            user.id(),
            user.email(),
            com.voltcanary.common.events.identity.AccountStatus.ACTIVE
        );
        version = assertRuntime(source.id(), "DISABLED", version);
        transitions.enable(user, device);
        version = assertRuntime(source.id(), "ACTIVE", version);

        sources.disable(user, device, source.id());
        version = assertRuntime(source.id(), "DISABLED", version);
        transitions.disable(user, device);
        transitions.enable(user, device);
        version = assertRuntime(source.id(), "DISABLED", version);

        accounts.syncUser(
            user.id(),
            user.email(),
            com.voltcanary.common.events.identity.AccountStatus.DELETED
        );
        assertRuntime(source.id(), "REVOKED", version);
    }

    private int runtimeCount(UUID source) {
        return jdbc.queryForObject(
            "select count(*) from device_event_outbox where topic='source.runtime-config.v1' and message_key=?",
            Integer.class,
            source.toString()
        );
    }

    @Test
    void reconciliationRepairsInactiveOwnersWithOldActivePublicationsWithoutRepeatedChurn() throws Exception {
        var user = new com.voltcanary.device.security.AuthenticatedUser(
            UUID.randomUUID(),
            "legacy-runtime@example.invalid",
            DeviceActorRole.USER
        );
        var headers = headersFor(user.id(), user.email());
        UUID device = restTemplate
            .exchange(
                "/devices",
                HttpMethod.POST,
                new HttpEntity<>(
                    java.util.Map.of("name", "Legacy runtime", "type", "FRIDGE"),
                    headers
                ),
                DeviceResponse.class
            )
            .getBody()
            .id();
        var source = sources.create(
            user,
            device,
            new com.voltcanary.device.dto.DataSourceRequest(
                com.voltcanary.common.events.device.DataSourceType.SMART_PLUG,
                com.voltcanary.common.events.device.DataSourceProtocol.REST,
                "legacy-" + UUID.randomUUID()
            )
        );
        long revision = assertRuntime(source.id(), "ACTIVE", 0);
        // Simulate owner rows written before lifecycle runtime publication was implemented.
        jdbc.update("UPDATE devices SET status='DISABLED' WHERE id=?", device);
        runtimeReconciliation.reconcile();
        revision = assertRuntime(source.id(), "DISABLED", revision);
        int count = runtimeCount(source.id());
        accounts.syncUser(
            user.id(),
            user.email(),
            com.voltcanary.common.events.identity.AccountStatus.ACTIVE
        );
        assertThat(runtimeCount(source.id())).isEqualTo(count);
        jdbc.update("UPDATE devices SET status='ACTIVE' WHERE id=?", device);
        // Restore the independently active source publication, then emulate an old account disable.
        transitions.disable(user, device);
        transitions.enable(user, device);
        revision = assertRuntime(source.id(), "ACTIVE", revision);
        jdbc.update("UPDATE accounts SET status='DISABLED' WHERE user_id=?", user.id());
        runtimeReconciliation.reconcile();
        assertRuntime(source.id(), "DISABLED", revision);
        count = runtimeCount(source.id());
        accounts.syncUser(
            user.id(),
            user.email(),
            com.voltcanary.common.events.identity.AccountStatus.DISABLED
        );
        assertThat(runtimeCount(source.id())).isEqualTo(count);
    }

    private long assertRuntime(UUID source, String status, long previousVersion) throws Exception {
        String payload = jdbc.queryForObject(
            "select payload_json from device_event_outbox where topic='source.runtime-config.v1' and message_key=? " +
                "order by created_at desc limit 1",
            String.class,
            source.toString()
        );
        var event = new com.fasterxml.jackson.databind.ObjectMapper().readTree(payload);
        assertThat(event.path("status").asText()).isEqualTo(status);
        long revision = event.path("configVersion").asLong();
        assertThat(revision).isGreaterThan(previousVersion);
        var recovered = internalSources.findInternal(source);
        assertThat(recovered.status()).isEqualTo(SourceStatus.valueOf(status));
        assertThat(recovered.configVersion()).isEqualTo(revision);
        var schema = jdbc.queryForObject(
            "select payload_json from device_event_outbox where topic='source.binding-schema.v1' and message_key like ? " +
                "order by created_at desc limit 1",
            String.class,
            source + ":%"
        );
        assertThat(
            new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(schema)
                .path("payload")
                .path("sourceActive")
                .asBoolean()
        ).isEqualTo("ACTIVE".equals(status));
        return revision;
    }

    @Test
    void firstReadCanProvisionAccountWithoutWritingInsideReadOnlyTransaction() {
        UUID user = UUID.randomUUID();
        HttpHeaders headers = headersFor(user, "first-read@example.invalid");
        var response = restTemplate.exchange(
            "/devices?limit=10",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            String.class
        );
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(
            jdbc.queryForObject(
                "select count(*) from accounts where user_id=?",
                Integer.class,
                user
            )
        ).isEqualTo(1);
    }

    @Test
    void receiptFailureAfterDeviceFlushRollsBackDeviceAndExistingOutboxTogether() {
        HttpHeaders owner = headersFor(UUID.randomUUID(), "receipt-after-flush@example.invalid");
        AccountResponse account = restTemplate
            .exchange(
                "/accounts/current",
                HttpMethod.GET,
                new HttpEntity<>(owner),
                AccountResponse.class
            )
            .getBody();
        String key = "forced-receipt-failure";
        owner.set("Idempotency-Key", key);
        var body = java.util.Map.of("name", "Rollback after flush", "type", "FRIDGE");
        jdbc.execute(
            "alter table device_creation_receipts add constraint test_receipt_failure check (idempotency_key <> 'forced-receipt-failure')"
        );
        try {
            var rejected = restTemplate.exchange(
                "/devices",
                HttpMethod.POST,
                new HttpEntity<>(body, owner),
                String.class
            );
            assertThat(rejected.getStatusCode().is2xxSuccessful()).isFalse();
            assertThat(
                jdbc.queryForObject(
                    "select count(*) from devices where account_id=?",
                    Integer.class,
                    account.id()
                )
            ).isZero();
            assertThat(
                jdbc.queryForObject(
                    "select count(*) from device_creation_receipts where account_id=?",
                    Integer.class,
                    account.id()
                )
            ).isZero();
            assertThat(
                jdbc.queryForObject(
                    "select count(*) from device_event_outbox where message_key=?",
                    Integer.class,
                    account.id().toString()
                )
            ).isZero();
        } finally {
            jdbc.execute(
                "alter table device_creation_receipts drop constraint test_receipt_failure"
            );
        }
        var retry = restTemplate.exchange(
            "/devices",
            HttpMethod.POST,
            new HttpEntity<>(body, owner),
            DeviceResponse.class
        );
        assertThat(retry.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(
            jdbc.queryForObject(
                "select count(*) from device_event_outbox where message_key=?",
                Integer.class,
                account.id().toString()
            )
        ).isEqualTo(1);
    }

    @Test
    void deviceCreationReceiptsAreAtomicScopedAndSurviveResourceDeletion() throws Exception {
        UUID user = UUID.randomUUID();
        HttpHeaders owner = headersFor(user, "receipt@example.invalid");
        AccountResponse account = restTemplate
            .exchange(
                "/accounts/current",
                HttpMethod.GET,
                new HttpEntity<>(owner),
                AccountResponse.class
            )
            .getBody();
        String key = "receipt-" + UUID.randomUUID();
        owner.set("Idempotency-Key", key);
        var body = java.util.Map.of("name", "Receipt device", "type", "FRIDGE");
        var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        var start = new java.util.concurrent.CountDownLatch(1);
        try {
            var calls = new java.util.ArrayList<
                java.util.concurrent.Future<ResponseEntity<DeviceResponse>>
            >();
            for (int i = 0; i < 8; i++) calls.add(
                pool.submit(() -> {
                    start.await();
                    return restTemplate.exchange(
                        "/devices",
                        HttpMethod.POST,
                        new HttpEntity<>(body, owner),
                        DeviceResponse.class
                    );
                })
            );
            start.countDown();
            var ids = new java.util.HashSet<UUID>();
            for (var call : calls) {
                var response = call.get(30, java.util.concurrent.TimeUnit.SECONDS);
                assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
                ids.add(response.getBody().id());
            }
            assertThat(ids).hasSize(1);
            assertThat(
                jdbc.queryForObject(
                    "select count(*) from devices where account_id=?",
                    Integer.class,
                    account.id()
                )
            ).isEqualTo(1);
            assertThat(
                jdbc.queryForObject(
                    "select count(*) from device_creation_receipts where account_id=?",
                    Integer.class,
                    account.id()
                )
            ).isEqualTo(1);
            assertThat(
                jdbc.queryForObject(
                    "select count(*) from device_event_outbox where message_key=?",
                    Integer.class,
                    account.id().toString()
                )
            ).isEqualTo(1);
            assertThat(
                restTemplate
                    .exchange(
                        "/devices",
                        HttpMethod.POST,
                        new HttpEntity<>(
                            java.util.Map.of("name", "Changed", "type", "FRIDGE"),
                            owner
                        ),
                        String.class
                    )
                    .getStatusCode()
            ).isEqualTo(HttpStatus.CONFLICT);
            HttpHeaders foreign = headersFor(UUID.randomUUID(), "receipt-other@example.invalid");
            foreign.set("Idempotency-Key", key);
            var other = restTemplate.exchange(
                "/devices",
                HttpMethod.POST,
                new HttpEntity<>(body, foreign),
                DeviceResponse.class
            );
            assertThat(other.getStatusCode().is2xxSuccessful()).isTrue();
            assertThat(ids).doesNotContain(other.getBody().id());
            UUID created = ids.iterator().next();
            assertThat(
                restTemplate
                    .exchange(
                        "/devices/" + created,
                        HttpMethod.DELETE,
                        new HttpEntity<>(owner),
                        String.class
                    )
                    .getStatusCode()
                    .is2xxSuccessful()
            ).isTrue();
            assertThat(
                restTemplate
                    .exchange(
                        "/devices",
                        HttpMethod.POST,
                        new HttpEntity<>(body, owner),
                        String.class
                    )
                    .getStatusCode()
            ).isEqualTo(HttpStatus.CONFLICT);
            assertThat(
                jdbc.queryForObject(
                    "select count(*) from device_creation_receipts where account_id=?",
                    Integer.class,
                    account.id()
                )
            ).isEqualTo(1);
            jdbc.update("update accounts set status='DISABLED' where id=?", account.id());
            assertThat(
                restTemplate
                    .exchange(
                        "/devices",
                        HttpMethod.POST,
                        new HttpEntity<>(body, owner),
                        String.class
                    )
                    .getStatusCode()
            ).isEqualTo(HttpStatus.FORBIDDEN);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void rejectedDeviceCreationDoesNotReserveTheKeyOrCreateAResource() {
        HttpHeaders owner = headersFor(UUID.randomUUID(), "receipt-rollback@example.invalid");
        AccountResponse account = restTemplate
            .exchange(
                "/accounts/current",
                HttpMethod.GET,
                new HttpEntity<>(owner),
                AccountResponse.class
            )
            .getBody();
        owner.set("Idempotency-Key", "rollback-" + UUID.randomUUID());
        var invalid = java.util.Map.of(
            "name",
            "No resource",
            "type",
            "FRIDGE",
            "locationId",
            UUID.randomUUID().toString()
        );
        assertThat(
            restTemplate
                .exchange(
                    "/devices",
                    HttpMethod.POST,
                    new HttpEntity<>(invalid, owner),
                    String.class
                )
                .getStatusCode()
                .is4xxClientError()
        ).isTrue();
        assertThat(
            jdbc.queryForObject(
                "select count(*) from device_creation_receipts where account_id=?",
                Integer.class,
                account.id()
            )
        ).isZero();
        assertThat(
            jdbc.queryForObject(
                "select count(*) from devices where account_id=?",
                Integer.class,
                account.id()
            )
        ).isZero();
        assertThat(
            restTemplate
                .exchange(
                    "/devices",
                    HttpMethod.POST,
                    new HttpEntity<>(
                        java.util.Map.of("name", "Valid resource", "type", "FRIDGE"),
                        owner
                    ),
                    DeviceResponse.class
                )
                .getStatusCode()
                .is2xxSuccessful()
        ).isTrue();
    }

    @Test
    void energyMeterRevisionsAreOwnerScopedOrderedAndRejectTopologyCycles() {
        UUID user = UUID.randomUUID();
        HttpHeaders owner = headersFor(user, "energy-owner@example.invalid");
        AccountResponse account = restTemplate
            .exchange(
                "/accounts/current",
                HttpMethod.GET,
                new HttpEntity<>(owner),
                AccountResponse.class
            )
            .getBody();
        HttpHeaders foreign = headersFor(UUID.randomUUID(), "energy-foreign@example.invalid");
        restTemplate.exchange(
            "/accounts/current",
            HttpMethod.GET,
            new HttpEntity<>(foreign),
            AccountResponse.class
        );
        UUID type = jdbc.queryForObject(
            "SELECT id FROM device_types WHERE code='FRIDGE'",
            UUID.class
        );
        UUID parentDevice = UUID.randomUUID(),
            childDevice = UUID.randomUUID();
        for (UUID id : new UUID[] { parentDevice, childDevice }) {
            jdbc.update(
                "INSERT INTO devices(id,account_id,device_type_id,name,status,created_at,updated_at) VALUES (?,?,?,'DEMO meter','ACTIVE',now(),now())",
                id,
                account.id(),
                type
            );
        }
        UUID parent = UUID.randomUUID(),
            child = UUID.randomUUID();
        var sourceBody = java.util.Map.of(
            "sourceType",
            "SMART_PLUG",
            "protocol",
            "REST",
            "externalId",
            "DEMO-meter-source"
        );
        String parentSource = restTemplate
            .exchange(
                "/devices/" + parentDevice + "/data-sources",
                HttpMethod.POST,
                new HttpEntity<>(sourceBody, owner),
                com.voltcanary.device.dto.DataSourceResponse.class
            )
            .getBody()
            .id()
            .toString();
        String childSource = restTemplate
            .exchange(
                "/devices/" + childDevice + "/data-sources",
                HttpMethod.POST,
                new HttpEntity<>(sourceBody, owner),
                com.voltcanary.device.dto.DataSourceResponse.class
            )
            .getBody()
            .id()
            .toString();
        java.time.Instant start = java.time.Instant.parse("2026-10-08T00:00:00Z");
        var initial = new com.voltcanary.device.dto.EnergyMeterRequest(
            0,
            parent,
            null,
            parentSource,
            EnergyMeterDefinition.Method.COUNTER_DELTA,
            900,
            start,
            java.util.List.of()
        );
        String path = "/devices/" + parentDevice + "/energy-meter";
        var created = restTemplate.exchange(
            path,
            HttpMethod.PUT,
            new HttpEntity<>(initial, owner),
            com.voltcanary.common.business.EnergyMeterDefinition.class
        );
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(created.getBody().revision()).isEqualTo(1);
        assertThat(
            restTemplate
                .exchange(path, HttpMethod.PUT, new HttpEntity<>(initial, owner), String.class)
                .getStatusCode()
        ).isEqualTo(HttpStatus.CONFLICT);
        assertThat(
            restTemplate
                .exchange(path, HttpMethod.GET, new HttpEntity<>(foreign), String.class)
                .getStatusCode()
        ).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(
            restTemplate
                .exchange(path, HttpMethod.PUT, new HttpEntity<>(initial, foreign), String.class)
                .getStatusCode()
        ).isEqualTo(HttpStatus.NOT_FOUND);
        var foreignSource = new com.voltcanary.device.dto.EnergyMeterRequest(
            0,
            child,
            parent,
            parentSource,
            EnergyMeterDefinition.Method.POWER_INTEGRAL,
            900,
            start,
            java.util.List.of()
        );
        assertThat(
            restTemplate
                .exchange(
                    "/devices/" + childDevice + "/energy-meter",
                    HttpMethod.PUT,
                    new HttpEntity<>(foreignSource, owner),
                    String.class
                )
                .getStatusCode()
        ).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        var childRequest = new com.voltcanary.device.dto.EnergyMeterRequest(
            0,
            child,
            parent,
            childSource,
            EnergyMeterDefinition.Method.POWER_INTEGRAL,
            900,
            start,
            java.util.List.of()
        );
        assertThat(
            restTemplate
                .exchange(
                    "/devices/" + childDevice + "/energy-meter",
                    HttpMethod.PUT,
                    new HttpEntity<>(childRequest, owner),
                    String.class
                )
                .getStatusCode()
        ).isEqualTo(HttpStatus.OK);
        var cycle = new com.voltcanary.device.dto.EnergyMeterRequest(
            1,
            parent,
            child,
            parentSource,
            EnergyMeterDefinition.Method.COUNTER_DELTA,
            900,
            start.plusSeconds(3600),
            java.util.List.of()
        );
        assertThat(
            restTemplate
                .exchange(path, HttpMethod.PUT, new HttpEntity<>(cycle, owner), String.class)
                .getStatusCode()
        ).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        var replacement = new com.voltcanary.device.dto.EnergyMeterRequest(
            1,
            UUID.randomUUID(),
            null,
            parentSource,
            EnergyMeterDefinition.Method.COUNTER_DELTA,
            900,
            start.plusSeconds(3600),
            java.util.List.of()
        );
        assertThat(
            restTemplate
                .exchange(path, HttpMethod.PUT, new HttpEntity<>(replacement, owner), String.class)
                .getStatusCode()
        ).isEqualTo(HttpStatus.OK);
        var history = restTemplate
            .exchange(
                path,
                HttpMethod.GET,
                new HttpEntity<>(owner),
                com.voltcanary.common.business.EnergyMeterDefinition[].class
            )
            .getBody();
        assertThat(history).hasSize(2);
        assertThat(history[0].effectiveTo()).isEqualTo(start.plusSeconds(3600));
        assertThat(history[1].physicalMeterId()).isEqualTo(replacement.physicalMeterId());
        jdbc.update("UPDATE accounts SET status='DISABLED' WHERE id=?", account.id());
        assertThat(
            restTemplate
                .exchange(path, HttpMethod.GET, new HttpEntity<>(owner), String.class)
                .getStatusCode()
        ).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void laterDevicesAndFilteredMaintenanceRemainReachableAndOwnerScoped() {
        UUID user = UUID.randomUUID();
        HttpHeaders headers = headersFor(user, "pagination@example.com");
        AccountResponse account = restTemplate
            .exchange(
                "/accounts/current",
                HttpMethod.GET,
                new HttpEntity<>(headers),
                AccountResponse.class
            )
            .getBody();
        UUID location = UUID.randomUUID();
        UUID otherLocation = UUID.randomUUID();
        for (UUID id : new UUID[] { location, otherLocation }) {
            jdbc.update(
                "insert into locations (id,account_id,name,created_at,updated_at) values (?,?,?,now(),now())",
                id,
                account.id(),
                "Page location"
            );
        }
        UUID type = jdbc.queryForObject(
            "select id from device_types where code='FRIDGE'",
            UUID.class
        );
        long prefix = UUID.randomUUID().getMostSignificantBits();
        UUID first = null;
        UUID last = null;
        for (int index = 1; index <= 120; index++) {
            UUID id = new UUID(prefix, index);
            if (index == 1) first = id;
            if (index == 120) last = id;
            jdbc.update(
                "insert into devices (id,account_id,location_id,device_type_id,name,status,created_at,updated_at) values (?,?,?,?,?,'ACTIVE','2026-01-01','2026-01-01')",
                id,
                account.id(),
                index == 120 ? otherLocation : location,
                type,
                "Device " + index
            );
        }
        ResponseEntity<DeviceResponse[]> page = restTemplate.exchange(
            "/devices?offset=100&limit=20",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            DeviceResponse[].class
        );
        assertThat(page.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(page.getBody())
            .hasSize(20)
            .extracting(DeviceResponse::name)
            .contains("Device 101", "Device 120");
        UUID operationPrefix = UUID.randomUUID();
        for (int index = 1; index <= 225; index++) {
            UUID operation = new UUID(operationPrefix.getMostSignificantBits(), index);
            jdbc.update(
                "insert into maintenance_operations (id,account_id,title,start_at,end_at,created_at,updated_at) values (?,?,?,'2026-01-01','2026-01-02',now(),now())",
                operation,
                account.id(),
                "Operation " + index
            );
            jdbc.update(
                "insert into maintenance_windows (id,account_id,device_id,operation_id,title,start_at,end_at,created_at,updated_at) values (?,?,?,?,?,'2026-01-01','2026-01-02',now(),now())",
                UUID.randomUUID(),
                account.id(),
                index > 210 ? last : first,
                operation,
                "Operation " + index
            );
        }
        var later = restTemplate.exchange(
            "/maintenance-operations?offset=200&limit=25",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            MaintenanceOperationResponse[].class
        );
        assertThat(later.getBody())
            .hasSize(25)
            .extracting(MaintenanceOperationResponse::title)
            .contains("Operation 201", "Operation 225");
        var filtered = restTemplate.exchange(
            "/maintenance-operations?locationId=" +
                otherLocation +
                "&status=FINISHED&offset=10&limit=10",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            MaintenanceOperationResponse[].class
        );
        assertThat(filtered.getBody())
            .hasSize(5)
            .extracting(MaintenanceOperationResponse::title)
            .containsExactly(
                "Operation 221",
                "Operation 222",
                "Operation 223",
                "Operation 224",
                "Operation 225"
            );
        var membership = restTemplate.exchange(
            "/maintenance-operations?deviceIds=" + last + "&offset=10&limit=10",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            MaintenanceOperationResponse[].class
        );
        assertThat(membership.getBody()).hasSize(5);
        var foreign = restTemplate.exchange(
            "/maintenance-operations?locationId=" + otherLocation,
            HttpMethod.GET,
            new HttpEntity<>(headersFor(UUID.randomUUID(), "foreign@example.com")),
            MaintenanceOperationResponse[].class
        );
        assertThat(foreign.getBody()).isEmpty();
        var empty = restTemplate.exchange(
            "/maintenance-operations?offset=225&limit=10",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            MaintenanceOperationResponse[].class
        );
        assertThat(empty.getBody()).isEmpty();
        var from = java.time.Instant.parse("2026-01-01T00:00:00Z");
        var to = java.time.Instant.parse("2026-01-03T00:00:00Z");
        var readRequest = new com.voltcanary.common.web.DashboardOwnerReadRequest(
            user,
            account.id(),
            java.util.List.of(last),
            new com.voltcanary.common.web.DashboardOwnerReadRequest.TimeFrame(
                from,
                to,
                to,
                null,
                null
            ),
            java.util.Set.of(),
            java.util.List.of(),
            10,
            10,
            "ACTIVE",
            java.util.List.of()
        );
        var ownerRead = dashboardMaintenance.read(readRequest, java.util.List.of(last));
        assertThat(ownerRead.path("total").asInt()).isEqualTo(15);
        assertThat(ownerRead.path("rows").size()).isEqualTo(5);
        assertThat(ownerRead.path("rows").get(0).path("excludeFromAnalytics").asBoolean()).isTrue();
        assertThat(ownerRead.path("rows").get(0).path("excludeFromMl").asBoolean()).isTrue();
        assertThat(ownerRead.path("rows").get(0).path("status").asText()).isEqualTo("COMPLETED");
        assertThat(
            restTemplate
                .postForEntity("/internal/dashboard/maintenance", readRequest, String.class)
                .getStatusCode()
                .is4xxClientError()
        ).isTrue();
    }

    @Test
    void currentAccountIsCreatedInPostgres() {
        UUID userId = UUID.randomUUID();
        ResponseEntity<AccountResponse> response = restTemplate.exchange(
            "/accounts/current",
            HttpMethod.GET,
            new HttpEntity<>(headersFor(userId, "device-postgres@example.com")),
            AccountResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().userId()).isEqualTo(userId);
    }

    private HttpHeaders headersFor(UUID userId, String email) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(
            com.voltcanary.common.test.SignedUserTokens.create(userId, email, "USER")
        );
        headers.set("X-User-Email", email);
        headers.set("X-User-Role", "USER");
        return headers;
    }

    @Test
    void dashboardScopeCountsAll250AndNeverUsesSpoofedActorOrSourceSecrets() {
        UUID user = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        AccountResponse account = restTemplate
            .exchange(
                "/accounts/current",
                HttpMethod.GET,
                new HttpEntity<>(headersFor(user, "scope@example.invalid")),
                AccountResponse.class
            )
            .getBody();
        AccountResponse foreign = restTemplate
            .exchange(
                "/accounts/current",
                HttpMethod.GET,
                new HttpEntity<>(headersFor(other, "other@example.invalid")),
                AccountResponse.class
            )
            .getBody();
        UUID root = UUID.randomUUID();
        UUID child = UUID.randomUUID();
        UUID outside = UUID.randomUUID();
        jdbc.update(
            "INSERT INTO locations(id,account_id,name,created_at,updated_at,tags_json) VALUES(?,?,?,'2026-01-01','2026-01-01','[]')",
            root,
            account.id(),
            "Root"
        );
        jdbc.update(
            "INSERT INTO locations(id,account_id,parent_id,name,created_at,updated_at,tags_json) VALUES(?,?,?,?,'2026-01-01','2026-01-01','[\"kitchen\"]')",
            child,
            account.id(),
            root,
            "Child"
        );
        jdbc.update(
            "INSERT INTO locations(id,account_id,name,created_at,updated_at,tags_json) VALUES(?,?,?,'2026-01-01','2026-01-01','[]')",
            outside,
            account.id(),
            "Outside"
        );
        UUID type = jdbc.queryForObject(
            "SELECT id FROM device_types WHERE code='FRIDGE'",
            UUID.class
        );
        UUID first = null;
        for (int index = 0; index < 250; index++) {
            UUID id = UUID.randomUUID();
            if (index == 0) first = id;
            jdbc.update(
                "INSERT INTO devices(id,account_id,location_id,device_type_id,name,status,created_at,updated_at) VALUES(?,?,?,?,?,'ACTIVE','2026-01-01','2026-01-01')",
                id,
                account.id(),
                index % 2 == 0 ? child : outside,
                type,
                "Scope " + index
            );
        }
        UUID foreignDevice = UUID.randomUUID();
        jdbc.update(
            "INSERT INTO devices(id,account_id,device_type_id,name,status,created_at,updated_at) VALUES(?,?,?,'Hidden foreign name','ACTIVE','2026-01-01','2026-01-01')",
            foreignDevice,
            foreign.id(),
            type
        );
        jdbc.update(
            """
            INSERT INTO data_sources(id,device_id,name,type,source_type,source_id,protocol,enabled,status,
            adapter_config_json,created_at,updated_at) VALUES(?,?,'Source','SIMULATOR','SIMULATOR','scope-fixture','SIM',true,'ACTIVE',
            '{"pollIntervalMs":10000,"accessToken":"must-not-leak"}','2026-01-01','2026-01-01')
            """,
            UUID.randomUUID(),
            first
        );
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(
            com.voltcanary.common.test.SignedUserTokens.create(
                user,
                "scope@example.invalid",
                "USER"
            )
        );
        headers.set("X-Internal-Service-Token", IsolatedTestEnvironment.INTERNAL_TOKEN);
        headers.set("X-User-Id", other.toString());
        headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        var all = restTemplate.exchange(
            "/internal/dashboard/scope",
            HttpMethod.POST,
            new HttpEntity<>(java.util.Map.of("mode", "ALL", "accountId", foreign.id()), headers),
            com.voltcanary.device.dto.DashboardScopeResponse.class
        );
        assertThat(all.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(all.getBody().evaluatedCount()).isEqualTo(250);
        assertThat(all.getBody().requestedCount()).isEqualTo(250);
        assertThat(all.getBody().accountId()).isEqualTo(account.id());
        assertThat(all.getBody().devices()).hasSize(250);
        assertThat(all.getBody().deviceTagsSupported()).isFalse();
        UUID cadenceDeviceId = first;
        var cadenceDevice = all
            .getBody()
            .devices()
            .stream()
            .filter(entry -> entry.id().equals(cadenceDeviceId))
            .findFirst()
            .orElseThrow();
        assertThat(cadenceDevice.registrationStatus()).isEqualTo(
            com.voltcanary.common.events.device.DeviceStatus.ACTIVE
        );
        assertThat(cadenceDevice.cadenceSeconds()).isEqualTo(10L);
        assertThat(cadenceDevice.cadenceSource()).isEqualTo(
            com.voltcanary.common.business.dashboard.DashboardCadenceSource.SOURCE_CONFIGURATION
        );
        assertThat(cadenceDevice.sourcePolicy()).isEqualTo(
            com.voltcanary.common.business.dashboard.DashboardFreshnessPolicy.PERIODIC
        );
        for (Object invalidMode : java.util.List.of(
            0,
            1,
            true,
            "0",
            "UNKNOWN",
            "all",
            "RELATIVE"
        )) {
            var invalid = restTemplate.exchange(
                "/internal/dashboard/scope",
                HttpMethod.POST,
                new HttpEntity<>(java.util.Map.of("mode", invalidMode), headers),
                String.class
            );
            assertThat(invalid.getStatusCode())
                .as("scope mode %s", invalidMode)
                .isEqualTo(HttpStatus.BAD_REQUEST);
        }
        var unbound = restTemplate.exchange(
            "/internal/dashboard/scope",
            HttpMethod.POST,
            new HttpEntity<>(
                java.util.Map.of("mode", "UNBOUND", "deviceIds", java.util.List.of(first)),
                headers
            ),
            com.voltcanary.device.dto.DashboardScopeResponse.class
        );
        assertThat(unbound.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(unbound.getBody().evaluatedCount()).isZero();
        assertThat(unbound.getBody().devices()).isEmpty();
        assertThat(unbound.getBody().locations()).isEmpty();
        var fixedWithoutIds = restTemplate.exchange(
            "/internal/dashboard/scope",
            HttpMethod.POST,
            new HttpEntity<>(java.util.Map.of("mode", "FIXED"), headers),
            String.class
        );
        assertThat(fixedWithoutIds.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        UUID selected = first;
        assertThat(
            all
                .getBody()
                .devices()
                .stream()
                .filter(device -> device.id().equals(selected))
                .findFirst()
                .orElseThrow()
                .cadenceSeconds()
        ).isEqualTo(10L);
        var raw = restTemplate.exchange(
            "/internal/dashboard/scope",
            HttpMethod.POST,
            new HttpEntity<>(java.util.Map.of("mode", "ALL"), headers),
            String.class
        );
        assertThat(raw.getBody()).doesNotContain(
            "must-not-leak",
            "adapter_config_json",
            "Hidden foreign name"
        );
        var subtree = restTemplate.exchange(
            "/internal/dashboard/scope",
            HttpMethod.POST,
            new HttpEntity<>(
                java.util.Map.of(
                    "mode",
                    "DYNAMIC",
                    "locationIds",
                    java.util.List.of(root),
                    "includeSubtree",
                    true
                ),
                headers
            ),
            com.voltcanary.device.dto.DashboardScopeResponse.class
        );
        assertThat(subtree.getBody().evaluatedCount()).isEqualTo(125);
        var tagged = restTemplate.exchange(
            "/internal/dashboard/scope",
            HttpMethod.POST,
            new HttpEntity<>(
                java.util.Map.of("locationTags", java.util.List.of("kitchen")),
                headers
            ),
            com.voltcanary.device.dto.DashboardScopeResponse.class
        );
        assertThat(tagged.getBody().evaluatedCount()).isEqualTo(125);
        var denied = restTemplate.exchange(
            "/internal/dashboard/scope",
            HttpMethod.POST,
            new HttpEntity<>(
                java.util.Map.of("mode", "FIXED", "deviceIds", java.util.List.of(foreignDevice)),
                headers
            ),
            com.voltcanary.device.dto.DashboardScopeResponse.class
        );
        assertThat(denied.getBody().deniedBindingCount()).isEqualTo(1);
        assertThat(denied.getBody().devices()).isEmpty();
        jdbc.update("UPDATE accounts SET status='DISABLED' WHERE id=?", account.id());
        assertThat(
            restTemplate
                .exchange(
                    "/internal/dashboard/scope",
                    HttpMethod.POST,
                    new HttpEntity<>(java.util.Map.of("mode", "ALL"), headers),
                    String.class
                )
                .getStatusCode()
        ).isEqualTo(HttpStatus.FORBIDDEN);
    }
}
