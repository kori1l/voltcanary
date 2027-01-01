package com.voltcanary.device;

import static com.voltcanary.common.test.SqlStatementCounter.statementsOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;

import com.voltcanary.common.business.OperationalFact;
import com.voltcanary.common.business.OperationalFactCompleteness;
import com.voltcanary.common.business.OperationalFactKind;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.device.DataSourceProtocol;
import com.voltcanary.common.events.device.DataSourceType;
import com.voltcanary.common.events.device.SourceProcessingConfigEvent;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.events.telemetry.VariableContract;
import com.voltcanary.common.events.telemetry.VariableExpression;
import com.voltcanary.common.events.telemetry.VariableOrigin;
import com.voltcanary.common.events.telemetry.VariableUnit;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.test.SqlStatementCounter;
import com.voltcanary.common.web.Commercial;
import com.voltcanary.common.web.VehiclePositionTargets;
import com.voltcanary.device.business.OperationalFacts;
import com.voltcanary.device.commercial.Agreements;
import com.voltcanary.device.commercial.CommercialPolicy;
import com.voltcanary.device.commercial.TrialCleanup;
import com.voltcanary.device.commercial.UsageLedger;
import com.voltcanary.device.commercial.UsageLedger.SimulatorRun;
import com.voltcanary.device.config.InternalServiceAuth;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.dto.DataSourceRequest;
import com.voltcanary.device.dto.DeviceRequest;
import com.voltcanary.device.dto.LocationRequest;
import com.voltcanary.device.dto.PositionSources;
import com.voltcanary.device.dto.ReadableResources;
import com.voltcanary.device.exception.NotFoundException;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.security.DeviceActorRole;
import com.voltcanary.device.service.AccountService;
import com.voltcanary.device.service.BusinessResourceAuthorization;
import com.voltcanary.device.service.DataSourceService;
import com.voltcanary.device.service.DeviceReads;
import com.voltcanary.device.service.DeviceService;
import com.voltcanary.device.service.InternalDeviceQueries;
import com.voltcanary.device.service.InternalSourceReads;
import com.voltcanary.device.service.LocationService;
import com.voltcanary.device.service.PositionSourceReads;
import com.voltcanary.device.service.ReadableResourceQueries;
import com.voltcanary.device.variable.adapter.VariableLifecycleWorker;
import com.voltcanary.device.variable.application.VariableBindings;
import com.voltcanary.device.variable.application.VariableBundles;
import com.voltcanary.device.variable.application.VariableDefinitions;
import com.voltcanary.device.variable.port.VariableBindingAccess;
import com.voltcanary.device.workspace.ResourceGrantRepository;
import com.voltcanary.device.workspace.ResourceScopeKind;
import com.voltcanary.device.workspace.ResourceSubjectKind;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/** The number of statements must not follow the number of items. */
@SpringBootTest(
    properties = {
        "spring.datasource.url=jdbc:h2:mem:device-batch-reads;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=validate",
        "app.kafka.publish-enabled=false",
        "app.variables.activation-enabled=true",
    }
)
@Import(SqlStatementCounter.class)
class DeviceBatchReadsTest extends SignedUserTest {

    private static final int MANY = 5;
    private static final String TOKEN = "token of this test";

    @MockitoBean
    InternalServiceAuth internalAuth;

    @MockitoBean
    VariableLifecycleWorker worker;

    @Autowired
    DeviceService devices;

    @Autowired
    DeviceReads deviceReads;

    @Autowired
    LocationService locations;

    @Autowired
    ReadableResourceQueries readable;

    @Autowired
    DataSourceService sources;

    @Autowired
    InternalSourceReads internalSources;

    @Autowired
    AccountService accounts;

    @Autowired
    PositionSourceReads positions;

    @Autowired
    BusinessResourceAuthorization business;

    @Autowired
    OperationalFacts operations;

    @Autowired
    ResourceGrantRepository grants;

    @Autowired
    InternalDeviceQueries internal;

    @Autowired
    UsageLedger ledger;

    @Autowired
    Agreements agreements;

    @Autowired
    CommercialPolicy policy;

    @Autowired
    TrialCleanup trials;

    @Autowired
    VariableDefinitions variables;

    @Autowired
    VariableBindings bindings;

    @Autowired
    VariableBundles bundles;

    @Autowired
    VariableBindingAccess bindingAccess;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void checksAFleetWithTheSameStatementsAsOneVehicle() throws Exception {
        AuthenticatedUser owner = user();
        List<VehiclePositionTargets.Target> fleet = vehicles(owner);

        var one = statementsOf(() -> checkFleet(owner, fleet.subList(0, 1)));
        var many = statementsOf(() -> checkFleet(owner, fleet));

        assertThat(many).hasSameSizeAs(one).isNotEmpty();
    }

    @Test
    void readsPositionSourcesLikeTheSingleRead() throws Exception {
        AuthenticatedUser owner = user();
        List<PositionSources.Target> targets = vehicles(owner)
            .stream()
            .map(target -> new PositionSources.Target(target.deviceId(), target.sourceId()))
            .toList();
        List<PositionSources.Target> asked = new ArrayList<>(targets);
        asked.add(new PositionSources.Target(targets.getFirst().deviceId(), "unknown"));
        asked.add(new PositionSources.Target(UUID.randomUUID(), targets.getFirst().sourceId()));

        var expected = targets
            .stream()
            .map(target ->
                new PositionSources.Found(
                    target.deviceId(),
                    positions.source(TOKEN, target.deviceId(), target.sourceId())
                )
            )
            .toList();

        var one = statementsOf(() -> positionSources(targets.subList(0, 1)));
        var many = statementsOf(() -> assertThat(positionSources(asked)).isEqualTo(expected));

        assertThat(many).hasSameSizeAs(one).isNotEmpty();
    }

    @Test
    void readsPositionSourcesOnlyForAService() {
        doThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED))
            .when(internalAuth)
            .require(TOKEN);

        assertThatThrownBy(() -> positionSources(List.of())).isInstanceOf(
            ResponseStatusException.class
        );
    }

    @Test
    void refusesPositionSourcesWithoutBoundedTargets() {
        var target = new PositionSources.Target(UUID.randomUUID(), "source");
        for (var targets : List.of(
            List.<PositionSources.Target>of(),
            Collections.nCopies(101, target),
            List.of(new PositionSources.Target(null, "source"))
        )) {
            assertThatThrownBy(() -> positionSources(targets))
                .isInstanceOf(ApplicationFailure.class)
                .extracting(failure -> ((ApplicationFailure) failure).code())
                .isEqualTo(DeviceFailure.POSITION_SOURCE_TARGETS_INVALID);
        }
        assertThat(positionSources(Collections.nCopies(100, target))).isEmpty();
    }

    @Test
    void refusesAFleetForTheFirstWrongTarget() {
        AuthenticatedUser owner = user();
        var vehicle = vehicles(owner).getFirst();
        var foreign = vehicles(user()).getFirst();
        var unknownSource = new VehiclePositionTargets.Target(vehicle.deviceId(), "unknown");
        UUID fridge = device(owner, "FRIDGE");
        var wrongType = new VehiclePositionTargets.Target(fridge, source(owner, fridge));

        assertFleetFailure(owner, List.of(vehicle, foreign), DeviceFailure.DEVICE_ACCESS_DENIED);
        assertFleetFailure(
            owner,
            List.of(unknownSource, foreign),
            DeviceFailure.DEVICE_SOURCE_NOT_FOUND
        );
        assertFleetFailure(owner, List.of(vehicle, wrongType), DeviceFailure.FLEET_REQUEST_INVALID);
    }

    @Test
    void keepsOnlyDevicesOfTheAccountWithOneLookup() throws Exception {
        AuthenticatedUser owner = user();
        Set<UUID> owned = many(() -> device(owner, "FRIDGE"));
        UUID foreign = device(user(), "FRIDGE");
        Set<UUID> requested = new HashSet<>(owned);
        requested.add(foreign);

        var one = statementsOf(() -> subset(owner, Set.of(foreign)));
        var many = statementsOf(() -> assertThat(subset(owner, requested)).isEqualTo(owned));

        assertThat(many).hasSameSizeAs(one).isNotEmpty();
    }

    @Test
    void readsOperationalEvidenceOfAllDevicesTogether() throws Exception {
        AuthenticatedUser owner = user();
        List<UUID> owned = many(() -> device(owner, "FRIDGE"))
            .stream()
            .toList();
        Instant start = Instant.now().truncatedTo(ChronoUnit.SECONDS).minus(Duration.ofHours(1));
        owned.forEach(device -> recordStop(owner, device, start));

        var one = statementsOf(() -> evidence(owner, owned.subList(0, 1), start));
        var many = statementsOf(() ->
            assertThat(evidence(owner, owned, start))
                .allSatisfy(found ->
                    assertThat(found.facts())
                        .singleElement()
                        .returns(found.deviceId(), OperationalFact::deviceId)
                )
                .extracting(OperationalFacts.DeviceOperations::deviceId)
                .containsExactlyElementsOf(owned)
        );

        assertThat(many).hasSameSizeAs(one).isNotEmpty();
        UUID foreign = device(user(), "FRIDGE");
        assertThatThrownBy(() ->
            evidence(owner, List.of(owned.getFirst(), foreign), start)
        ).isInstanceOfSatisfying(ApplicationFailure.class, failure ->
            assertThat(failure.code()).isEqualTo(DeviceFailure.OPERATIONAL_SCOPE_CHANGED)
        );
    }

    @Test
    void readsDirectGrantsTogether() throws Exception {
        AuthenticatedUser owner = user();
        Set<UUID> owned = many(() -> device(owner, "FRIDGE"));
        UUID foreign = device(user(), "FRIDGE");
        UUID account = accounts.currentAccount(owner).getId();

        var statements = statementsOf(() ->
            assertThat(
                grants.devices(
                    account,
                    Stream.concat(owned.stream(), Stream.of(foreign))
                        .map(id -> grant(account, ResourceScopeKind.DEVICE, id))
                        .toList()
                )
            ).isEqualTo(owned)
        );

        assertThat(statements).hasSize(1);
        assertThat(grants.devices(account, List.of())).isEmpty();
    }

    @Test
    void registersFieldsOfASourceWithoutAStatementForEachField() throws Exception {
        AuthenticatedUser owner = user();
        UUID device = device(owner, "FRIDGE");

        var one = statementsOf(() -> sources.create(owner, device, telemetry(1)));
        var many = statementsOf(() -> sources.create(owner, device, telemetry(MANY)));

        assertThat(many).hasSameSizeAs(one);
        assertThat(
            jdbc.queryForObject(
                "select count(*) from cfg_source_field_identity i join data_sources s on s.id=i.source_id where s.device_id=?",
                Integer.class,
                device
            )
        ).isEqualTo(1 + MANY);
    }

    @Test
    void rebuildsACalculationBundleWithOneRevisionRead() throws Exception {
        AuthenticatedUser owner = user();
        UUID device = device(owner, "FRIDGE");
        UUID source = sources.create(owner, device, telemetry(1)).id();
        bindVariable(owner, device, source, "first");
        var one = statementsOf(() -> rebuild(owner, device, source));
        IntStream.range(1, MANY).forEach(index ->
            bindVariable(owner, device, source, "further" + index)
        );

        var many = statementsOf(() ->
            assertThat(rebuild(owner, device, source).bindings()).hasSize(MANY)
        );

        assertThat(many).hasSameSizeAs(one);
    }

    @Test
    void replacesAgreementsOfManyAccountsWithTheStatementsForOne() throws Exception {
        Set<UUID> group = many(() -> accounts.currentAccount(user()).getId());
        UUID single = accounts.currentAccount(user()).getId();
        var forOne = contract(Set.of(single));
        var forMany = contract(group);
        UUID operator = UUID.randomUUID();

        assertThatThrownBy(() ->
            agreements.provision(operator, new Agreements.Provision(forMany.agreement(), Set.of()))
        ).isInstanceOfSatisfying(ApplicationFailure.class, failure ->
            assertThat(failure.code()).isEqualTo(DeviceFailure.USAGE_CONFLICT)
        );
        var one = statementsOf(() -> agreements.provision(operator, forOne));
        var many = statementsOf(() -> agreements.provision(operator, forMany));

        assertThat(many).hasSameSizeAs(one);
        assertThat(agreements.at(group, Instant.now()).values())
            .hasSize(MANY)
            .allMatch(allocation -> allocation.plan() == Commercial.Plan.CONTRACT);
        assertThat(
            jdbc.queryForObject(
                "select count(*) from usage_audit where actor_id=? and action=?",
                Integer.class,
                operator,
                Agreements.Change.SUPERSEDED.name()
            )
        ).isEqualTo(1 + MANY);
    }

    @Test
    void answersLifecycleOfManyUsersInOneRead() throws Exception {
        List<UUID> users = many(UUID::randomUUID).stream().toList();
        users.forEach(id -> accounts.syncUser(id, null, AccountStatus.DISABLED));
        List<UUID> requested = Stream.concat(users.stream(), Stream.of(UUID.randomUUID())).toList();

        var statements = statementsOf(() ->
            assertThat(internal.accountLifecycles(TOKEN, requested))
                .hasSize(MANY)
                .allMatch(found -> found.status() == AccountStatus.DISABLED)
        );

        assertThat(statements).hasSize(1);
        assertThatThrownBy(() ->
            internal.accountLifecycles(TOKEN, Stream.generate(UUID::randomUUID).limit(101).toList())
        ).isInstanceOf(ApplicationFailure.class);
    }

    @Test
    void answersEverySimulatorRunLikeTheSingleCheck() throws Exception {
        UUID account = accounts.currentAccount(user()).getId();
        List<SimulatorRun> runs = IntStream.range(0, 3)
            .mapToObj(index -> new SimulatorRun(account, UUID.randomUUID()))
            .toList();
        runs.forEach(run -> assertThat(reserve(run).decision().allowed()).isTrue());

        var one = statementsOf(() -> ledger.reserveSimulatorRuns(runs.subList(0, 1)));
        var many = statementsOf(() ->
            assertThat(ledger.reserveSimulatorRuns(runs)).allSatisfy(answer -> {
                assertThat(answer.permit().replay()).isTrue();
                assertThat(answer.permit().decision().allowed()).isTrue();
            })
        );
        assertThat(many).hasSameSizeAs(one);

        // A finished run, a run over the limit and a stopped account do not affect the others.
        ledger.finish(
            new Commercial.Settlement(
                account,
                runs.get(1).operation(),
                Commercial.Outcome.CANCELLED,
                null,
                null,
                null
            )
        );
        UUID suspended = accounts.syncUser(UUID.randomUUID(), null, AccountStatus.DISABLED).getId();
        var answers = ledger.reserveSimulatorRuns(
            List.of(
                runs.get(1),
                new SimulatorRun(account, UUID.randomUUID()),
                new SimulatorRun(account, UUID.randomUUID()),
                new SimulatorRun(suspended, UUID.randomUUID()),
                runs.get(2)
            )
        );
        assertThat(answers)
            .extracting(answer -> answer.permit().decision().reason())
            .containsExactly(
                Commercial.Reason.CONFLICT,
                Commercial.Reason.AVAILABLE,
                Commercial.Reason.EXHAUSTED,
                Commercial.Reason.SUSPENDED,
                Commercial.Reason.AVAILABLE
            );
        assertThat(answers.getLast().permit()).isEqualTo(reserve(runs.get(2)));
    }

    @Test
    void readsAllocationsOfAllDemonstrationsTogether() throws Exception {
        demonstration();
        var one = statementsOf(() -> assertThat(trials.retention()).hasSize(1));
        IntStream.range(1, MANY).forEach(index -> demonstration());

        var many = statementsOf(() -> assertThat(trials.retention()).hasSize(MANY));

        assertThat(many).hasSameSizeAs(one);
    }

    @Test
    void checksASourceWithoutLoadingTheOthers() throws Exception {
        AuthenticatedUser owner = user();
        UUID device = device(owner, "FRIDGE");
        String first = source(owner, device);
        source(owner, device);

        assertThat(
            statementsOf(() -> assertThat(internalSources.exists(device, first)).isTrue())
        ).hasSize(1);
        assertThat(internalSources.exists(device, "unknown")).isFalse();
        assertThat(internalSources.exists(UUID.randomUUID(), first)).isFalse();
        accounts.syncUser(owner.id(), owner.email(), AccountStatus.DISABLED);
        assertThat(internalSources.exists(device, first)).isFalse();
    }

    @Test
    void answersReadableResourcesLikeTheSingleReads() throws Exception {
        AuthenticatedUser owner = user();
        AuthenticatedUser stranger = user();
        Set<UUID> mine = many(() -> device(owner, "FRIDGE"));
        UUID foreign = device(stranger, "FRIDGE");
        UUID myLocation = location(owner);
        UUID foreignLocation = location(stranger);
        var asked = new HashSet<>(mine);
        asked.add(foreign);

        var answer = readable.read(
            owner,
            new ReadableResources(asked, Set.of(myLocation, foreignLocation))
        );

        assertThat(answer).isEqualTo(new ReadableResources(mine, Set.of(myLocation)));
        assertThatThrownBy(() -> deviceReads.get(owner, foreign)).isInstanceOf(
            NotFoundException.class
        );
        assertThatThrownBy(() -> locations.get(owner, foreignLocation)).isInstanceOf(
            NotFoundException.class
        );
        var one = new ReadableResources(Set.of(mine.iterator().next()), Set.of(myLocation));
        var many = new ReadableResources(asked, Set.of(myLocation, foreignLocation));
        assertThat(statementsOf(() -> readable.read(owner, many)))
            .hasSameSizeAs(statementsOf(() -> readable.read(owner, one)))
            .isNotEmpty();
    }

    @Test
    void refusesTooManyReadableResources() {
        var ids = Stream.generate(UUID::randomUUID)
            .limit(ReadableResourceQueries.MAX_RESOURCES_PER_KIND + 1)
            .collect(Collectors.toSet());
        assertThatThrownBy(() ->
            readable.read(user(), new ReadableResources(ids, Set.of()))
        ).isInstanceOfSatisfying(ApplicationFailure.class, failure ->
            assertThat(failure.code()).isEqualTo(DeviceFailure.READABLE_RESOURCES_TOO_MANY)
        );
    }

    private void checkFleet(AuthenticatedUser owner, List<VehiclePositionTargets.Target> targets) {
        assertThat(
            positions.fleet(TOKEN, new VehiclePositionTargets(owner.id(), targets))
        ).containsEntry("allowed", true);
    }

    private void assertFleetFailure(
        AuthenticatedUser owner,
        List<VehiclePositionTargets.Target> targets,
        DeviceFailure expected
    ) {
        assertThatThrownBy(() -> checkFleet(owner, targets)).isInstanceOfSatisfying(
            ApplicationFailure.class,
            failure -> assertThat(failure.code()).isEqualTo(expected)
        );
    }

    private List<VehiclePositionTargets.Target> vehicles(AuthenticatedUser owner) {
        return many(() -> device(owner, "VEHICLE"))
            .stream()
            .map(device -> new VehiclePositionTargets.Target(device, source(owner, device)))
            .toList();
    }

    private List<PositionSources.Found> positionSources(List<PositionSources.Target> targets) {
        return positions.sources(TOKEN, new PositionSources.Request(targets));
    }

    private Set<UUID> subset(AuthenticatedUser owner, Set<UUID> requested) {
        return business.subset(owner, null, null, ResourceAction.TARIFF_READ, requested);
    }

    private List<OperationalFacts.DeviceOperations> evidence(
        AuthenticatedUser owner,
        List<UUID> devices,
        Instant start
    ) {
        return operations.read(owner, null, null, devices, start, start.plus(Duration.ofHours(1)));
    }

    private void recordStop(AuthenticatedUser owner, UUID device, Instant start) {
        UUID source = sources.create(owner, device, telemetry(1)).id();
        operations.save(
            owner,
            null,
            null,
            new OperationalFact(
                null,
                0,
                device,
                source,
                "stop-1",
                OperationalFactKind.values()[0],
                OperationalFactCompleteness.COMPLETED,
                start,
                start.plusSeconds(1),
                "Confirmed stop",
                null
            ),
            true
        );
    }

    private static ResourceGrantRepository.Grant grant(
        UUID account,
        ResourceScopeKind kind,
        UUID resource
    ) {
        return new ResourceGrantRepository.Grant(
            UUID.randomUUID(),
            account,
            UUID.randomUUID(),
            ResourceSubjectKind.USER,
            ResourceAction.TELEMETRY_READ,
            kind,
            resource
        );
    }

    private void bindVariable(AuthenticatedUser owner, UUID device, UUID source, String key) {
        UUID variable = variables
            .create(
                owner,
                "FRIDGE",
                new VariableDefinitions.Draft(
                    key,
                    key,
                    VariableOrigin.DERIVED,
                    VariableUnit.CELSIUS,
                    Map.of("x", new VariableContract.Input(VariableUnit.CELSIUS, null, null)),
                    VariableExpression.input("x"),
                    null,
                    null,
                    null
                )
            )
            .definition()
            .id();
        variables.publish(
            owner,
            "FRIDGE",
            variable,
            new VariableDefinitions.Publication(1, 1, true)
        );
        bindings.save(
            owner,
            device,
            source,
            new VariableBindings.Edit(variable, 1, 0, Map.of("x", "field0"), true)
        );
    }

    private SourceProcessingConfigEvent rebuild(AuthenticatedUser owner, UUID device, UUID source) {
        UUID account = accounts.currentAccount(owner).getId();
        return transactions.execute(status ->
            bundles.rebuild(bindingAccess.source(account, device, source, true))
        );
    }

    private Agreements.Provision contract(Set<UUID> group) {
        Instant start = Instant.now();
        var replaced = agreements
            .at(group, start)
            .values()
            .stream()
            .map(Agreements.Allocation::revision)
            .collect(Collectors.toSet());
        return new Agreements.Provision(
            new Commercial.Agreement(
                UUID.randomUUID(),
                new Commercial.Payer(UUID.randomUUID(), null),
                new Commercial.PlanRevision(
                    UUID.randomUUID(),
                    Commercial.Plan.CONTRACT,
                    1,
                    1,
                    policy.getTrial()
                ),
                start,
                start.plus(Duration.ofDays(1)),
                Commercial.State.ACTIVE,
                group.stream().map(Commercial.AccountRef::new).collect(Collectors.toSet())
            ),
            replaced
        );
    }

    private Commercial.Permit reserve(SimulatorRun run) {
        return ledger.reserve(
            Commercial.Request.one(run.account(), run.operation(), Commercial.Meter.SIMULATOR)
        );
    }

    private void demonstration() {
        UUID device = device(user(), "FRIDGE");
        jdbc.update("update usage_device set temporary_demo=true where device_id=?", device);
    }

    private UUID device(AuthenticatedUser owner, String type) {
        return devices
            .create(owner, new DeviceRequest(null, "Counted device", type, null, null, Map.of()))
            .id();
    }

    private UUID location(AuthenticatedUser owner) {
        return locations
            .create(
                owner,
                new LocationRequest(null, "Counted location", null, null, null, null, null, null)
            )
            .id();
    }

    private String source(AuthenticatedUser owner, UUID device) {
        String externalId = "source-" + UUID.randomUUID();
        sources.create(
            owner,
            device,
            new DataSourceRequest(DataSourceType.SENSOR, DataSourceProtocol.REST, externalId)
        );
        return externalId;
    }

    private static DataSourceRequest telemetry(int fields) {
        return new DataSourceRequest(
            DataSourceType.SENSOR,
            DataSourceProtocol.REST,
            "fields-" + UUID.randomUUID(),
            Map.of(
                "telemetryPolicy",
                Map.of(
                    "fields",
                    IntStream.range(0, fields)
                        .mapToObj(index ->
                            Map.of(
                                "path",
                                "field" + index,
                                "key",
                                "field" + index,
                                "label",
                                "Field " + index,
                                "type",
                                "number",
                                "unit",
                                "C",
                                "store",
                                true,
                                "display",
                                true
                            )
                        )
                        .toList()
                )
            ),
            Map.of(),
            Map.of(),
            null
        );
    }

    private static <T> Set<T> many(Supplier<T> item) {
        return Stream.generate(item).limit(MANY).collect(Collectors.toSet());
    }

    private static AuthenticatedUser user() {
        return new AuthenticatedUser(UUID.randomUUID(), "batch@example.com", DeviceActorRole.USER);
    }
}
