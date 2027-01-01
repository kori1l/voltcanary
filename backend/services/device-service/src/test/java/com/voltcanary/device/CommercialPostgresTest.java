package com.voltcanary.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.device.DataSourceProtocol;
import com.voltcanary.common.events.device.DataSourceType;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.security.OrganizationCapability;
import com.voltcanary.common.security.WorkspaceAuthorization.Membership;
import com.voltcanary.common.security.WorkspaceRole;
import com.voltcanary.common.web.Commercial;
import com.voltcanary.common.web.Commercial.AccountRef;
import com.voltcanary.common.web.Commercial.Agreement;
import com.voltcanary.common.web.Commercial.Meter;
import com.voltcanary.common.web.Commercial.Outcome;
import com.voltcanary.common.web.Commercial.Payer;
import com.voltcanary.common.web.Commercial.Phase;
import com.voltcanary.common.web.Commercial.Plan;
import com.voltcanary.common.web.Commercial.PlanRevision;
import com.voltcanary.common.web.Commercial.Reason;
import com.voltcanary.common.web.Commercial.Request;
import com.voltcanary.common.web.Commercial.Retention;
import com.voltcanary.common.web.Commercial.Settlement;
import com.voltcanary.common.web.Commercial.State;
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.common.web.OrganizationSelection;
import com.voltcanary.common.web.UsageDenied;
import com.voltcanary.device.commercial.Agreements;
import com.voltcanary.device.commercial.CommercialPolicy;
import com.voltcanary.device.commercial.TemporaryDemos;
import com.voltcanary.device.commercial.TrialCleanup;
import com.voltcanary.device.commercial.UsageLedger;
import com.voltcanary.device.controller.CommercialController;
import com.voltcanary.device.dto.DataSourceRequest;
import com.voltcanary.device.dto.DeviceRequest;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.security.DeviceActorRole;
import com.voltcanary.device.service.AccountService;
import com.voltcanary.device.service.DataSourceService;
import com.voltcanary.device.service.DeviceCsv;
import com.voltcanary.device.service.DeviceService;
import com.voltcanary.device.settings.InternalServiceProperties;
import com.voltcanary.device.workspace.CurrentWorkspaceMembership;
import com.voltcanary.device.workspace.OrganizationAccounts;
import com.voltcanary.device.workspace.OrganizationPermissions;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Tag("docker")
@Tag("docker")
@Testcontainers
@DirtiesContext
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "app.commercial.trial.DEVICE=2",
        "app.commercial.trial.TURN=1",
        "app.commercial.trial.CONCURRENCY=1",
        "app.commercial.operator-token=fixture-operator",
    }
)
class CommercialPostgresTest {

    private static final long MEMBERSHIP_VERSION = 1L;
    private static final int RACE_PARTIES = 2;
    private static final long START_TIMEOUT_SECONDS = 10L;
    private static final Duration HISTORY_TIMEOUT = Duration.ofSeconds(10);
    private static final String OPERATOR_HEADER = "X-Commercial-Operator";
    private static final String OPERATOR_SECRET = "fixture-operator";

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
    UsageLedger ledger;

    @Autowired
    Agreements agreements;

    @Autowired
    CommercialPolicy policy;

    @Autowired
    TrialCleanup cleanup;

    @Autowired
    DeviceService devices;

    @Autowired
    DeviceCsv deviceCsv;

    @Autowired
    AccountService accounts;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    OrganizationAccounts organizations;

    @MockitoBean
    CurrentWorkspaceMembership memberships;

    @Autowired
    CommercialController controller;

    private static final Duration PERIOD = Duration.ofDays(1);
    private static final long TWO_DEVICES = 2;
    private static final String EMAIL = "test@example.invalid";
    private final UUID actor = UUID.randomUUID();
    private final AuthenticatedUser user = new AuthenticatedUser(
        actor,
        EMAIL,
        DeviceActorRole.USER
    );

    private UUID personal(UUID id) {
        return accounts.syncUser(id, EMAIL, AccountStatus.ACTIVE).getId();
    }

    private UUID company() {
        var workspace = UUID.randomUUID();
        when(memberships.require(workspace, actor)).thenReturn(
            new Membership(workspace, actor, WorkspaceRole.OWNER, MEMBERSHIP_VERSION, List.of())
        );
        return organizations.provision(actor, workspace, workspace.toString(), true).accountId();
    }

    private Agreements.Allocation current(UUID id) {
        return agreements.at(id, Instant.now());
    }

    private Request one(UUID id, Meter meter) {
        return Request.one(id, UUID.randomUUID(), meter);
    }

    private Agreements.Provision contract(Set<AccountRef> refs, State state) {
        var start = Instant.now();
        var revisions = refs
            .stream()
            .map(ref -> current(ref.id()))
            .filter(a -> a.until().isAfter(start))
            .map(Agreements.Allocation::revision)
            .collect(Collectors.toSet());
        return new Agreements.Provision(
            new Agreement(
                UUID.randomUUID(),
                new Payer(UUID.randomUUID(), null),
                new PlanRevision(
                    UUID.randomUUID(),
                    Plan.CONTRACT,
                    PERIOD.toDays(),
                    (int) PERIOD.toDays(),
                    policy.getTrial()
                ),
                start,
                start.plus(PERIOD),
                state,
                refs
            ),
            revisions
        );
    }

    @Autowired
    DataSourceService sources;

    @Autowired
    OrganizationPermissions permissions;

    @Autowired
    InternalServiceProperties internal;

    @Value("${local.server.port}")
    int port;

    private HttpResponse<String> history(UUID account, String credential) throws Exception {
        var request = HttpRequest.newBuilder(
            URI.create("http://127.0.0.1:" + port + "/internal/commercial/accounts/" + account)
        ).timeout(HISTORY_TIMEOUT);
        if (credential != null) {
            request.header(OPERATOR_HEADER, credential);
        }
        try (var client = HttpClient.newBuilder().connectTimeout(HISTORY_TIMEOUT).build()) {
            return client.send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    @Test
    void operatorHistoryIsScopedOrderedAndExcludesPaymentReferences() throws Exception {
        UUID account = personal(actor);
        UUID unrelated = company();
        var trial = current(account);
        var replacement = contract(Set.of(new AccountRef(account)), State.ACTIVE);
        agreements.provision(actor, replacement);
        var contract = replacement.agreement();
        assertThat(history(account, null).statusCode()).isEqualTo(400);
        assertThat(history(account, internal.getServiceToken()).statusCode()).isEqualTo(403);
        var response = history(account, OPERATOR_SECRET);
        assertThat(response.statusCode()).isEqualTo(200);
        var json = new ObjectMapper();
        var rows = json.readTree(response.body());
        assertThat(rows.size()).isEqualTo(2);
        var latest = rows.get(0);
        assertThat(latest.properties())
            .extracting(Map.Entry::getKey)
            .containsExactlyInAnyOrder(
                "id",
                "agreement_id",
                "payer_id",
                "plan_kind",
                "state",
                "starts_at",
                "ends_at",
                "period_days",
                "price_micros",
                "limits_json"
            );
        assertThat(latest.get("id").asText()).isEqualTo(contract.plan().id().toString());
        assertThat(latest.get("agreement_id").asText()).isEqualTo(contract.id().toString());
        assertThat(latest.get("payer_id").asText()).isEqualTo(contract.payer().id().toString());
        assertThat(latest.get("plan_kind").asText()).isEqualTo("CONTRACT");
        assertThat(latest.get("state").asText()).isEqualTo("ACTIVE");
        assertThat(latest.get("price_micros").longValue()).isEqualTo(contract.plan().priceMicros());
        assertThat(latest.get("period_days").intValue()).isEqualTo(contract.plan().periodDays());
        assertThat(
            json.readTree(latest.get("limits_json").textValue()).get("DEVICE").longValue()
        ).isEqualTo(TWO_DEVICES);
        assertThat(rows.get(1).get("id").asText()).isEqualTo(trial.revision().toString());
        assertThat(rows.get(1).get("ends_at")).isEqualTo(latest.get("starts_at"));
        assertThat(Instant.parse(latest.get("ends_at").asText())).isAfter(
            Instant.parse(latest.get("starts_at").asText())
        );
        var other = json.readTree(history(unrelated, OPERATOR_SECRET).body());
        assertThat(other.size()).isOne();
        assertThat(other.get(0).get("id").asText()).isEqualTo(
            current(unrelated).revision().toString()
        );
        assertThat(history(UUID.randomUUID(), OPERATOR_SECRET).body()).isEqualTo("[]");
    }

    @Test
    void serviceProtocolSurvivesClientRestartAndProtectsRealHistory() {
        UUID id = personal(actor);
        var base = "http://127.0.0.1:" + port;
        var client = new CommercialClient(base, internal.getServiceToken());
        var request = one(id, Meter.TURN);
        assertThat(client.require(request).replay()).isFalse();
        var restarted = new CommercialClient(base, internal.getServiceToken());
        assertThat(restarted.require(request).replay()).isTrue();
        assertThatThrownBy(() -> restarted.require(one(id, Meter.TURN))).isInstanceOfSatisfying(
            UsageDenied.class,
            error -> assertThat(error.decision().reason()).isEqualTo(Reason.EXHAUSTED)
        );
        var device = devices
            .create(user, new DeviceRequest(null, "Converted", "FRIDGE", null, null, null))
            .id();
        jdbc.update("update usage_device set temporary_demo=true where device_id=?", device);
        sources.create(
            user,
            device,
            new DataSourceRequest(
                DataSourceType.SMART_PLUG,
                DataSourceProtocol.REST,
                "physical-" + device
            )
        );
        assertThat(
            jdbc.queryForObject(
                "select temporary_demo from usage_device where device_id=?",
                Boolean.class,
                device
            )
        ).isFalse();
        expire(id);
        cleanup.sweep();
        assertThat(
            jdbc.queryForObject(
                "select count(*) from devices where id=? and deleted_at is null",
                Long.class,
                device
            )
        ).isOne();
    }

    @Test
    void employeesCompeteForOnePhysicalSlot() throws Exception {
        UUID workspace = UUID.randomUUID();
        when(memberships.require(workspace, actor)).thenReturn(
            new Membership(workspace, actor, WorkspaceRole.OWNER, MEMBERSHIP_VERSION, List.of())
        );
        var account = organizations.provision(actor, workspace, "Company", true).accountId();
        UUID colleague = UUID.randomUUID();
        when(memberships.require(workspace, colleague)).thenReturn(
            new Membership(
                workspace,
                colleague,
                WorkspaceRole.MANAGER,
                MEMBERSHIP_VERSION,
                List.of()
            )
        );
        for (var employee : List.of(actor, colleague)) {
            personal(employee);
            permissions.replace(
                actor,
                workspace,
                employee,
                Set.of(OrganizationCapability.EQUIPMENT),
                true
            );
        }
        var first = new AuthenticatedUser(
            actor,
            EMAIL,
            DeviceActorRole.USER,
            workspace,
            OrganizationCapability.EQUIPMENT
        );
        var second = new AuthenticatedUser(
            colleague,
            EMAIL,
            DeviceActorRole.USER,
            workspace,
            OrganizationCapability.EQUIPMENT
        );
        var request = new DeviceRequest(null, "Inventory", "FRIDGE", null, null, null);
        devices.create(first, request);
        var barrier = new CyclicBarrier(RACE_PARTIES);
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var results = List.of(first, second)
                .stream()
                .map(employee ->
                    workers.submit(() -> {
                        barrier.await(START_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                        try {
                            devices.create(employee, request);
                            return Reason.AVAILABLE;
                        } catch (UsageDenied denied) {
                            assertThat(denied.decision().remaining()).isZero();
                            return denied.decision().reason();
                        }
                    })
                )
                .toList();
            assertThat(
                List.of(results.getFirst().get(), results.getLast().get())
            ).containsExactlyInAnyOrder(Reason.EXHAUSTED, Reason.AVAILABLE);
        }
        assertThat(
            jdbc.queryForObject(
                "select count(*) from devices where account_id=?",
                Long.class,
                account
            )
        ).isEqualTo(TWO_DEVICES);
    }

    @Test
    void poolRaceAndReplay() throws Exception {
        var privateId = personal(actor);
        var first = company();
        var second = company();
        var pool = contract(Set.of(new AccountRef(first), new AccountRef(second)), State.ACTIVE);
        assertThatThrownBy(() -> controller.provision("invalid", actor, pool)).isInstanceOf(
            ResponseStatusException.class
        );
        assertThatThrownBy(() ->
            agreements.provision(actor, new Agreements.Provision(pool.agreement(), Set.of()))
        ).isInstanceOf(ApplicationFailure.class);
        agreements.provision(actor, pool);
        assertThat(ledger.reserve(one(first, Meter.DEVICE)).decision().remaining()).isOne();
        var barrier = new CyclicBarrier(RACE_PARTIES);
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = workers.submit(() -> compete(first, barrier));
            var b = workers.submit(() -> compete(second, barrier));
            assertThat(List.of(a.get(), b.get())).containsExactlyInAnyOrder(
                Reason.AVAILABLE,
                Reason.EXHAUSTED
            );
        }
        assertThat(ledger.allowance(privateId).remaining().get(Meter.DEVICE)).isEqualTo(
            TWO_DEVICES
        );
        var turn = one(first, Meter.TURN);
        ledger.reserve(turn);
        assertThat(ledger.reserve(turn).replay()).isTrue();
        assertThatThrownBy(() ->
            ledger.reserve(new Request(first, turn.operation(), Meter.TURN, 1, 0, 0, "changed"))
        ).isInstanceOf(ApplicationFailure.class);
        assertThat(ledger.reserve(one(second, Meter.TURN)).decision().reason()).isEqualTo(
            Reason.EXHAUSTED
        );
        assertThat(ledger.reserve(one(privateId, Meter.TURN)).decision().allowed()).isTrue();
        jdbc.update(
            "update usage_revision set starts_at=starts_at-interval '1 day',ends_at=ends_at-interval '1 day' where id in (select revision_id from usage_allocation where account_id in (?,?))",
            first,
            second
        );
        jdbc.update(
            "update usage_revision set ends_at=ends_at+interval '1 day' where id=?",
            pool.agreement().plan().id()
        );
        jdbc.update(
            "update usage_operation set recorded_at=recorded_at-interval '1 day' where operation_id=?",
            turn.operation()
        );
        assertThat(ledger.reserve(one(second, Meter.TURN)).decision().allowed()).isTrue();
        assertThat(ledger.reserve(turn).replay()).isTrue();
    }

    private Reason compete(UUID account, CyclicBarrier barrier) throws Exception {
        barrier.await(START_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        return ledger.reserve(one(account, Meter.DEVICE)).decision().reason();
    }

    @Autowired
    TemporaryDemos demos;

    @Test
    void demoExpiresOnContractWhileConnectedDeviceRemains() {
        var id = personal(actor);
        agreements.provision(actor, contract(Set.of(new AccountRef(id)), State.ACTIVE));
        var expired = createDemo("Expired demo");
        var connected = createDemo("Connected demo");
        assertThat(demos.state(id, expired).temporary()).isTrue();
        assertThat(demos.state(id, expired).expiresAt()).isAfter(Instant.now());
        assertThat(demos.state(UUID.randomUUID(), expired).temporary()).isFalse();
        demos.sweep();
        assertThat(active(id)).containsExactlyInAnyOrder(expired, connected);
        sources.create(
            user,
            connected,
            new DataSourceRequest(
                DataSourceType.SMART_PLUG,
                DataSourceProtocol.REST,
                "physical-" + connected
            )
        );
        assertThat(demos.state(id, connected).temporary()).isFalse();
        jdbc.update("update usage_device set demo_expires_at=now() where account_id=?", id);
        demos.sweep();
        demos.sweep();
        assertThat(active(id)).containsExactly(connected);
    }

    private List<UUID> active(UUID account) {
        return jdbc.queryForList(
            "select id from devices where account_id=? and deleted_at is null",
            UUID.class,
            account
        );
    }

    private UUID createDemo(String name) {
        var request = new MockHttpServletRequest();
        request.addHeader(Commercial.DEMO, Boolean.TRUE.toString());
        request.addHeader(OrganizationSelection.AGENT_PROOF, internal.getServiceToken());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            return devices
                .create(user, new DeviceRequest(null, name, "FRIDGE", null, null, null))
                .id();
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    void bulkRollbackPartialReconciliationAndFinalDeletion() {
        var id = personal(actor);
        assertThatThrownBy(() ->
            deviceCsv.importCsv(user, "a,FRIDGE\nb,FRIDGE\nc,FRIDGE")
        ).isInstanceOf(UsageDenied.class);
        assertThat(ledger.allowance(id).remaining().get(Meter.DEVICE)).isEqualTo(TWO_DEVICES);
        var demo = devices
            .create(user, new DeviceRequest(null, "Demo", "FRIDGE", null, null, null))
            .id();
        var other = devices
            .create(user, new DeviceRequest(null, "Real", "FRIDGE", null, null, null))
            .id();
        jdbc.update("update usage_device set temporary_demo=true where device_id=?", demo);
        assertThat(cleanup.retention())
            .extracting(Retention::device)
            .contains(demo)
            .doesNotContain(other);
        expire(id);
        cleanup.sweep();
        cleanup.sweep();
        assertThat(
            jdbc.queryForList(
                "select id from devices where account_id=? and deleted_at is null",
                UUID.class,
                id
            )
        ).containsExactly(other);
        agreements.provision(actor, contract(Set.of(new AccountRef(id)), State.ACTIVE));
        assertThat(ledger.allowance(id).remaining().get(Meter.DEVICE)).isZero();
        jdbc.update("update device_deletions set status='COMPLETED' where device_id=?", demo);
        assertThat(ledger.allowance(id).remaining().get(Meter.DEVICE)).isOne();
        jdbc.update(
            "update usage_operation set phase=?,deadline=now(),remaining=1,units=2 where operation_id in (select operation_id from usage_device where device_id=?)",
            Phase.RESERVED.name(),
            other
        );
        ledger.reconcile();
        ledger.reconcile();
        assertThat(ledger.allowance(id).remaining().get(Meter.DEVICE)).isOne();
        assertThat(
            jdbc.queryForObject(
                "select count(*) from usage_operation where account_id=? and phase=?",
                Long.class,
                id,
                Phase.COMMITTED.name()
            )
        ).isEqualTo(TWO_DEVICES);
    }

    private void expire(UUID id) {
        jdbc.update(
            "update usage_revision set starts_at=starts_at-interval '2 days', ends_at=now() where id=?",
            current(id).revision()
        );
    }

    @Autowired
    TransactionTemplate transactions;

    @Test
    void conversionAndSuspensionPreserveDemo() throws Exception {
        var id = personal(actor);
        var demo = devices
            .create(user, new DeviceRequest(null, "Demo", "FRIDGE", null, null, null))
            .id();
        jdbc.update("update usage_device set temporary_demo=true where device_id=?", demo);
        expire(id);
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var started = new CountDownLatch(1);
            var sweep = transactions.execute(status -> {
                agreements.lock();
                var job = workers.submit(() -> {
                    started.countDown();
                    cleanup.sweep();
                });
                try {
                    assertThat(started.await(START_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                agreements.provision(actor, contract(Set.of(new AccountRef(id)), State.ACTIVE));
                return job;
            });
            sweep.get(START_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
        assertThat(ledger.allowance(id).remaining().get(Meter.DEVICE)).isOne();
        agreements.provision(actor, contract(Set.of(new AccountRef(id)), State.SUSPENDED));
        assertThat(ledger.reserve(one(id, Meter.TURN)).decision().reason()).isEqualTo(
            Reason.SUSPENDED
        );
        assertThat(
            jdbc.queryForObject(
                "select count(*) from devices where id=? and deleted_at is null",
                Long.class,
                demo
            )
        ).isOne();
    }

    @Test
    void independentGlobalAndPoolCeilings() {
        var id = personal(actor);
        var other = personal(UUID.randomUUID());
        var scoped = new EnumMap<>(policy.getTrial());
        scoped.put(Meter.SIMULATOR, 1L);
        scoped.put(Meter.NOTIFICATION, 0L);
        scoped.put(Meter.OUTBOUND, 0L);
        var original = policy.getGlobal().get(Meter.INGRESS);
        var providerLimit = policy.getGlobal().get(Meter.PROVIDER);
        try {
            policy.getGlobal().put(Meter.PROVIDER, 0L);
            assertThat(ledger.reserve(one(id, Meter.PROVIDER)).decision().reason()).isEqualTo(
                Reason.GLOBAL_LIMIT
            );
        } finally {
            policy.getGlobal().put(Meter.PROVIDER, providerLimit);
        }
        var proposal = contract(Set.of(new AccountRef(id)), State.ACTIVE);
        var a = proposal.agreement();
        var p = a.plan();
        agreements.provision(
            actor,
            new Agreements.Provision(
                new Agreement(
                    a.id(),
                    a.payer(),
                    new PlanRevision(p.id(), p.kind(), p.priceMicros(), p.periodDays(), scoped),
                    a.startsAt(),
                    a.endsAt(),
                    a.state(),
                    a.accounts()
                ),
                proposal.replaces()
            )
        );
        assertThat(ledger.reserve(one(id, Meter.NOTIFICATION)).decision().reason()).isEqualTo(
            Reason.EXHAUSTED
        );
        assertThat(ledger.reserve(one(id, Meter.OUTBOUND)).decision().reason()).isEqualTo(
            Reason.EXHAUSTED
        );
        var run = one(id, Meter.SIMULATOR);
        assertThat(ledger.reserve(run).deadline()).isBeforeOrEqualTo(
            Instant.now().plusSeconds(scoped.get(Meter.SIMULATOR_SECONDS))
        );
        assertThat(ledger.reserve(one(id, Meter.SIMULATOR)).decision().reason()).isEqualTo(
            Reason.EXHAUSTED
        );
        jdbc.update(
            "update usage_operation set deadline=now() where operation_id=?",
            run.operation()
        );
        ledger.reconcile();
        assertThatThrownBy(() -> ledger.reserve(run)).isInstanceOf(ApplicationFailure.class);
        assertThat(ledger.reserve(one(id, Meter.SIMULATOR)).decision().allowed()).isTrue();
        try {
            policy.getGlobal().put(Meter.INGRESS, 0L);
            for (var account : List.of(id, other)) {
                assertThat(
                    ledger.reserve(one(account, Meter.INGRESS)).decision().reason()
                ).isEqualTo(Reason.GLOBAL_LIMIT);
            }
        } finally {
            policy.getGlobal().put(Meter.INGRESS, original);
        }
        assertThat(ledger.reserve(one(id, Meter.INGRESS)).oldestReading()).isBefore(Instant.now());
    }

    @Test
    void providerCeilingsAndRecovery() {
        var account = personal(actor);
        long cap = policy.getTrial().get(Meter.COST_MICROS);
        var attempt = new Request(account, UUID.randomUUID(), Meter.PROVIDER, 1, 1, cap, "fixture");
        assertThat(ledger.reserve(attempt).decision().allowed()).isTrue();
        assertThat(ledger.reserve(one(account, Meter.PROVIDER)).decision().meter()).isEqualTo(
            Meter.CONCURRENCY
        );
        var cancelled = new Settlement(
            account,
            attempt.operation(),
            Outcome.CANCELLED,
            null,
            null,
            null
        );
        ledger.finish(cancelled);
        ledger.finish(cancelled);
        var retry = new Request(account, UUID.randomUUID(), Meter.PROVIDER, 1, 1, cap, "retry");
        ledger.reserve(retry);
        ledger.finish(new Settlement(account, retry.operation(), Outcome.FAILED, 1L, 0L, cap));
        assertThat(
            ledger
                .reserve(new Request(account, UUID.randomUUID(), Meter.PROVIDER, 1, 1, 1, "retry"))
                .decision()
                .meter()
        ).isEqualTo(Meter.COST_MICROS);
        agreements.stop(actor, true);
        try {
            assertThat(ledger.reserve(one(account, Meter.SIMULATOR)).decision().reason()).isEqualTo(
                Reason.STOPPED
            );
        } finally {
            agreements.stop(actor, false);
        }
        expire(account);
        assertThat(ledger.reserve(one(account, Meter.SIMULATOR)).decision().reason()).isEqualTo(
            Reason.EXPIRED
        );
    }
}
