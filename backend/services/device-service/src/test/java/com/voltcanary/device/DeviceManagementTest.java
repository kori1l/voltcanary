package com.voltcanary.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.events.device.DataSourceProtocol;
import com.voltcanary.common.events.device.DataSourceType;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.events.device.MaintenanceOutcomeSource;
import com.voltcanary.common.events.device.MaintenanceOutcomeType;
import com.voltcanary.common.events.device.MaintenanceStatus;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.test.IsolatedTestEnvironment;
import com.voltcanary.common.test.SignedUserTokens;
import com.voltcanary.device.audit.AuditedAction;
import com.voltcanary.device.audit.DeviceAuditService;
import com.voltcanary.device.domain.MaintenanceWindow;
import com.voltcanary.device.dto.AccountResponse;
import com.voltcanary.device.dto.DataSourceResponse;
import com.voltcanary.device.dto.DeviceAnalyticsConfigResponse;
import com.voltcanary.device.dto.DeviceResponse;
import com.voltcanary.device.dto.LocationResponse;
import com.voltcanary.device.dto.MaintenanceOperationResponse;
import com.voltcanary.device.dto.MaintenanceOutcomeResponse;
import com.voltcanary.device.dto.MaintenanceWindowResponse;
import com.voltcanary.device.dto.SensorResponse;
import com.voltcanary.device.dto.SourceConnectionMatch;
import com.voltcanary.device.dto.SourceTokenResponse;
import com.voltcanary.device.event.DeviceRegistryEventPublisher;
import com.voltcanary.device.event.RegistryAction;
import com.voltcanary.device.event.RegistryResource;
import com.voltcanary.device.event.SourceRuntimeConfigEventPublisher;
import com.voltcanary.device.repository.DataSourceRepository;
import com.voltcanary.device.repository.DeviceRepository;
import com.voltcanary.device.service.DeviceDeletionFinalization;
import com.voltcanary.device.service.DeviceDeletionService;
import com.voltcanary.device.template.TelemetryTemplates;
import jakarta.persistence.EntityManagerFactory;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.assertj.core.api.Assertions;
import org.hibernate.SessionFactory;
import org.hibernate.StaleStateException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@AutoConfigureTestRestTemplate
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "spring.datasource.url=jdbc:h2:mem:device-management-test;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.open-in-view=false",
        "app.kafka.publish-enabled=false",
    }
)
class DeviceManagementTest extends SignedUserTest {

    @Test
    void matchesModbusParametersBeforeRejectingAnIndependentBindingAndKeepsAccountsSeparate() throws Exception {
        final int firstUnit = 1;
        final int secondUnit = 2;
        final int modbusPort = 502;
        final String endpointHost = "gateway.example.invalid";
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        var ownerLocation = createLocation(owner, "Owner location");
        var first = createDevice(owner, ownerLocation.id(), "Primary");
        var alias = createDevice(owner, ownerLocation.id(), "Alias");
        var foreign = createDevice(
            other,
            createLocation(other, "Other location").id(),
            "Independent"
        );

        var candidate = Map.of("host", endpointHost, "port", modbusPort, "unitId", firstUnit);
        var original = sourceWrite(
            owner,
            first.id(),
            null,
            DataSourceProtocol.MODBUS_TCP,
            "original",
            Map.of("host", endpointHost.toUpperCase(Locale.ROOT))
        );
        assertThat(original.getStatusCode()).isEqualTo(HttpStatus.OK);
        var originalId = original.getBody().id();
        assertThat(
            connectionLookup(owner, DataSourceProtocol.MODBUS_TCP, candidate)
        ).containsExactly(
            new SourceConnectionMatch(
                first.id(),
                first.name(),
                originalId,
                SourceConnectionMatch.Kind.SAME_TARGET
            )
        );
        assertThat(connectionLookup(other, DataSourceProtocol.MODBUS_TCP, candidate)).isEmpty();

        assertThat(
            sourceWrite(
                owner,
                alias.id(),
                null,
                DataSourceProtocol.MODBUS_TCP,
                "another-name",
                candidate
            ).getStatusCode()
        ).isEqualTo(HttpStatus.CONFLICT);
        var distinct = sourceWrite(
            owner,
            alias.id(),
            null,
            DataSourceProtocol.MODBUS_TCP,
            "other-unit",
            Map.of("host", endpointHost, "unitId", secondUnit)
        );
        assertThat(distinct.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(
            sourceWrite(
                owner,
                alias.id(),
                distinct.getBody().id(),
                DataSourceProtocol.MODBUS_TCP,
                "reconfigured",
                candidate
            ).getStatusCode()
        ).isEqualTo(HttpStatus.CONFLICT);
        assertThat(
            sourceWrite(
                owner,
                first.id(),
                originalId,
                DataSourceProtocol.MODBUS_TCP,
                "renamed",
                candidate
            ).getStatusCode()
        ).isEqualTo(HttpStatus.OK);

        var independent = sourceWrite(
            other,
            foreign.id(),
            null,
            DataSourceProtocol.MODBUS_TCP,
            "independent",
            candidate
        );
        assertThat(independent.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(connectionLookup(other, DataSourceProtocol.MODBUS_TCP, candidate))
            .extracting(SourceConnectionMatch::deviceId)
            .containsExactly(foreign.id());
        assertThat(connectionLookup(owner, DataSourceProtocol.MODBUS_TCP, candidate))
            .extracting(SourceConnectionMatch::dataSourceId)
            .containsExactly(originalId);
    }

    @Test
    void keepsSharedHttpAndOpcEndpointsAdvisoryAndChecksHslByProviderKey() throws Exception {
        UUID owner = UUID.randomUUID();
        var location = createLocation(owner, "Shared endpoints");
        var first = createDevice(owner, location.id(), "First");
        var second = createDevice(owner, location.id(), "Second");
        var http = Map.of("url", "https://gateway.example.invalid:443/readings");
        var opc = Map.of("endpointUrl", "opc.tcp://gateway.example.invalid:4840");
        var hsl = Map.of(
            "provider",
            "HSL_HFP",
            "transportMode",
            "bus",
            "externalVehicleId",
            "0012-01324"
        );
        assertThat(
            sourceWrite(
                owner,
                first.id(),
                null,
                DataSourceProtocol.HTTP_POLLING,
                "http-first",
                http
            ).getStatusCode()
        ).isEqualTo(HttpStatus.OK);
        assertThat(
            connectionLookup(
                owner,
                DataSourceProtocol.HTTP_POLLING,
                Map.of("endpoint", "https://GATEWAY.example.invalid/readings")
            )
        )
            .extracting(SourceConnectionMatch::kind)
            .containsExactly(SourceConnectionMatch.Kind.SHARED_ENDPOINT);
        assertThat(
            sourceWrite(
                owner,
                second.id(),
                null,
                DataSourceProtocol.HTTP_POLLING,
                "http-second",
                http
            ).getStatusCode()
        ).isEqualTo(HttpStatus.OK);
        assertThat(
            sourceWrite(
                owner,
                first.id(),
                null,
                DataSourceProtocol.OPC_UA,
                "opc",
                opc
            ).getStatusCode()
        ).isEqualTo(HttpStatus.OK);
        assertThat(
            connectionLookup(
                owner,
                DataSourceProtocol.OPC_UA,
                Map.of("endpointUrl", "opc.tcp://gateway.example.invalid/")
            )
        )
            .extracting(SourceConnectionMatch::kind)
            .containsExactly(SourceConnectionMatch.Kind.SHARED_ENDPOINT);
        assertThat(
            sourceWrite(
                owner,
                first.id(),
                null,
                DataSourceProtocol.REST,
                "hsl-first",
                hsl
            ).getStatusCode()
        ).isEqualTo(HttpStatus.OK);
        assertThat(
            sourceWrite(
                owner,
                second.id(),
                null,
                DataSourceProtocol.REST,
                "hsl-second",
                hsl
            ).getStatusCode()
        ).isEqualTo(HttpStatus.CONFLICT);
        assertThat(connectionLookup(owner, DataSourceProtocol.REST, hsl))
            .extracting(SourceConnectionMatch::deviceId)
            .containsExactly(first.id());
    }

    private List<SourceConnectionMatch> connectionLookup(
        UUID owner,
        DataSourceProtocol protocol,
        Map<String, ?> config
    ) {
        var result = restTemplate.exchange(
            "/devices/data-source-matches",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of("protocol", protocol, "adapterConfig", config),
                headersFor(owner, "sensor-owner@example.invalid")
            ),
            SourceConnectionMatch[].class
        );
        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.OK);
        return List.of(result.getBody());
    }

    private ResponseEntity<DataSourceResponse> sourceWrite(
        UUID owner,
        UUID device,
        UUID source,
        DataSourceProtocol protocol,
        String externalId,
        Map<String, ?> config
    ) throws Exception {
        String path = "/devices/" + device + "/data-sources";
        var result = restTemplate.exchange(
            source == null ? path : path + "/" + source,
            source == null ? HttpMethod.POST : HttpMethod.PATCH,
            new HttpEntity<>(
                Map.of(
                    "sourceType",
                    DataSourceType.API,
                    "protocol",
                    protocol,
                    "externalId",
                    externalId,
                    "adapterConfig",
                    config
                ),
                headersFor(owner, "sensor-owner@example.invalid")
            ),
            String.class
        );
        return ResponseEntity.status(result.getStatusCode()).body(
            result.getStatusCode().is2xxSuccessful()
                ? objectMapper.readValue(result.getBody(), DataSourceResponse.class)
                : null
        );
    }

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Test
    void rejectsAnIndirectLocationCycleWithoutChangingTheExistingHierarchy() {
        UUID user = UUID.randomUUID();
        var a = createLocation(user, "Cycle A");
        var b = createLocation(user, "Cycle B");
        var headers = headersFor(user, "cycle@example.com");
        var first = restTemplate.exchange(
            "/locations/" + a.id(),
            HttpMethod.PATCH,
            new HttpEntity<>(Map.of("name", "Cycle A", "parentId", b.id().toString()), headers),
            LocationResponse.class
        );
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        var cycle = restTemplate.exchange(
            "/locations/" + b.id(),
            HttpMethod.PATCH,
            new HttpEntity<>(Map.of("name", "Cycle B", "parentId", a.id().toString()), headers),
            String.class
        );
        assertThat(cycle.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        var unchanged = restTemplate.exchange(
            "/locations/" + b.id(),
            HttpMethod.GET,
            new HttpEntity<>(headers),
            LocationResponse.class
        );
        assertThat(unchanged.getBody().parentId()).isNull();
    }

    @Test
    void maintenanceStateFiltersUseTheSameTypedVocabularyForWindowsAndOperations() {
        UUID user = UUID.randomUUID();
        var device = createDevice(
            user,
            createLocation(user, "State filter location").id(),
            "State filter device"
        );
        Instant now = Instant.now();
        var finishedWindowAge = Duration.ofHours(2);
        var activeWindowAge = Duration.ofMinutes(1);
        var scheduledWindowDelay = Duration.ofHours(1);
        var cancelledWindowDelay = Duration.ofHours(2);
        var finished = createAuditWindow(user, device.id(), now.minus(finishedWindowAge));
        var active = createAuditWindow(user, device.id(), now.minus(activeWindowAge));
        var scheduled = createAuditWindow(user, device.id(), now.plus(scheduledWindowDelay));
        var cancelled = createAuditWindow(user, device.id(), now.plus(cancelledWindowDelay));
        var headers = headersFor(user, "maintenance-filter@example.invalid");
        var cancellation = restTemplate.exchange(
            "/maintenance-operations/" + cancelled.operationId() + "/cancel",
            HttpMethod.POST,
            new HttpEntity<>(Map.of("reason", "Filter contract"), headers),
            String.class
        );
        assertThat(cancellation.getStatusCode()).isEqualTo(HttpStatus.OK);
        var fixtures = Map.of(
            MaintenanceStatus.SCHEDULED,
            scheduled,
            MaintenanceStatus.ACTIVE,
            active,
            MaintenanceStatus.FINISHED,
            finished,
            MaintenanceStatus.CANCELLED,
            cancelled
        );
        for (var entry : fixtures.entrySet()) {
            String filter = entry.getKey().name().toLowerCase(Locale.ROOT);
            var windows = restTemplate.exchange(
                "/devices/" + device.id() + "/maintenance-windows?status=" + filter,
                HttpMethod.GET,
                new HttpEntity<>(headers),
                MaintenanceWindowResponse[].class
            );
            assertThat(windows.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(windows.getBody())
                .extracting(MaintenanceWindowResponse::id)
                .containsExactly(entry.getValue().id());
            assertThat(windows.getBody()[0].status()).isEqualTo(entry.getKey());
            var operations = restTemplate.exchange(
                "/maintenance-operations?includeCancelled=true&status=" + filter,
                HttpMethod.GET,
                new HttpEntity<>(headers),
                MaintenanceOperationResponse[].class
            );
            assertThat(operations.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(operations.getBody())
                .extracting(MaintenanceOperationResponse::id)
                .containsExactly(entry.getValue().operationId());
            assertThat(operations.getBody()[0].status()).isEqualTo(entry.getKey());
        }
        for (String filter : List.of("all", "ALL", "")) {
            var windows = restTemplate.exchange(
                "/devices/" + device.id() + "/maintenance-windows?status=" + filter,
                HttpMethod.GET,
                new HttpEntity<>(headers),
                MaintenanceWindowResponse[].class
            );
            assertThat(windows.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(windows.getBody()).hasSize(fixtures.size());
        }
        for (String path : List.of(
            "/devices/" + device.id() + "/maintenance-windows",
            "/maintenance-operations"
        )) {
            for (String invalid : List.of("0", "1", "true", "UNKNOWN")) {
                assertThat(
                    restTemplate
                        .exchange(
                            path + "?status=" + invalid,
                            HttpMethod.GET,
                            new HttpEntity<>(headers),
                            String.class
                        )
                        .getStatusCode()
                )
                    .as("%s status=%s", path, invalid)
                    .isEqualTo(HttpStatus.BAD_REQUEST);
            }
        }
    }

    @Test
    void maintenanceStatusIsFilteredBeforeLimitAndOffset() {
        UUID user = UUID.randomUUID();
        var location = createLocation(user, "Paging maintenance");
        var device = createDevice(user, location.id(), "Paging device");
        var now = Instant.now();
        var older = createAuditWindow(user, device.id(), now.minusSeconds(7200));
        var newer = createAuditWindow(user, device.id(), now.minusSeconds(3600));
        createAuditWindow(user, device.id(), now.plusSeconds(3600));
        var first = restTemplate.exchange(
            "/devices/" + device.id() + "/maintenance-windows?status=FINISHED&limit=1&offset=0",
            HttpMethod.GET,
            new HttpEntity<>(headersFor(user, "paging@example.com")),
            MaintenanceWindowResponse[].class
        );
        var second = restTemplate.exchange(
            "/devices/" + device.id() + "/maintenance-windows?status=FINISHED&limit=1&offset=1",
            HttpMethod.GET,
            new HttpEntity<>(headersFor(user, "paging@example.com")),
            MaintenanceWindowResponse[].class
        );
        assertThat(first.getBody())
            .extracting(MaintenanceWindowResponse::id)
            .containsExactly(newer.id());
        assertThat(second.getBody())
            .extracting(MaintenanceWindowResponse::id)
            .containsExactly(older.id());
    }

    @Test
    void staleMaintenanceWritesCannotOverwriteACommittedUpdate() {
        UUID user = UUID.randomUUID();
        var location = createLocation(user, "Optimistic maintenance");
        var device = createDevice(user, location.id(), "Optimistic device");
        var window = createAuditWindow(user, device.id(), Instant.now().plusSeconds(3600));
        var first = entityManagerFactory.createEntityManager();
        var second = entityManagerFactory.createEntityManager();
        try {
            first.getTransaction().begin();
            second.getTransaction().begin();
            var winner = first.find(MaintenanceWindow.class, window.id());
            var stale = second.find(MaintenanceWindow.class, window.id());
            winner.setTitle("Committed maintenance edit");
            first.getTransaction().commit();
            stale.setTitle("Lost update");
            Assertions.assertThatThrownBy(() ->
                second.getTransaction().commit()
            ).hasRootCauseInstanceOf(StaleStateException.class);
        } finally {
            if (first.getTransaction().isActive()) {
                first.getTransaction().rollback();
            }
            if (second.getTransaction().isActive()) {
                second.getTransaction().rollback();
            }
            first.close();
            second.close();
        }
        var actual = restTemplate.exchange(
            "/devices/" + device.id() + "/maintenance-windows/" + window.id(),
            HttpMethod.GET,
            new HttpEntity<>(headersFor(user, "optimistic@example.com")),
            MaintenanceWindowResponse.class
        );
        assertThat(actual.getBody().title()).isEqualTo("Committed maintenance edit");
    }

    @Test
    void operationListQueryCountDoesNotGrowWithOperationsAndTheirDevices() {
        UUID user = UUID.randomUUID();
        var location = createLocation(user, "Batch maintenance");
        var first = createDevice(user, location.id(), "Batch device A");
        var second = createDevice(user, location.id(), "Batch device B");
        var headers = headersFor(user, "batch@example.com");
        for (int index = 0; index < 8; index++) {
            var start = Instant.now().plusSeconds(3600 + 3600L * index);
            var created = restTemplate.exchange(
                "/maintenance-operations",
                HttpMethod.POST,
                new HttpEntity<>(
                    Map.of(
                        "title",
                        "Batch " + index,
                        "deviceIds",
                        List.of(first.id(), second.id()),
                        "startAt",
                        start.toString(),
                        "endAt",
                        start.plusSeconds(600).toString()
                    ),
                    headers
                ),
                MaintenanceOperationResponse.class
            );
            assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        }
        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        boolean enabled = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);
        try {
            statistics.clear();
            var one = restTemplate.exchange(
                "/maintenance-operations?limit=1",
                HttpMethod.GET,
                new HttpEntity<>(headers),
                MaintenanceOperationResponse[].class
            );
            long singleQueries = statistics.getPrepareStatementCount();
            statistics.clear();
            var many = restTemplate.exchange(
                "/maintenance-operations?limit=8",
                HttpMethod.GET,
                new HttpEntity<>(headers),
                MaintenanceOperationResponse[].class
            );
            long batchQueries = statistics.getPrepareStatementCount();
            assertThat(one.getBody()).hasSize(1);
            assertThat(many.getBody())
                .hasSize(8)
                .allSatisfy(operation -> assertThat(operation.devices()).hasSize(2));
            assertThat(batchQueries).isLessThanOrEqualTo(singleQueries + 1);
        } finally {
            statistics.setStatisticsEnabled(enabled);
        }
    }

    private MaintenanceWindowResponse createAuditWindow(UUID user, UUID device, Instant start) {
        var created = restTemplate.exchange(
            "/devices/" + device + "/maintenance-windows",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of(
                    "title",
                    "Audit maintenance",
                    "startAt",
                    start.toString(),
                    "endAt",
                    start.plusSeconds(600).toString()
                ),
                headersFor(user, "maintenance-audit@example.com")
            ),
            MaintenanceWindowResponse.class
        );
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        return created.getBody();
    }

    @Test
    void directHttpNeverAcceptsIdentityHeadersOrLetsThemOverrideTheSignedActor() {
        UUID owner = UUID.randomUUID();
        UUID foreign = UUID.randomUUID();
        HttpHeaders spoofed = new HttpHeaders();
        spoofed.set("X-User-Id", owner.toString());
        spoofed.set("X-User-Email", "owner@example.invalid");
        spoofed.set("X-User-Role", "ADMIN");
        spoofed.set("X-Internal-Service-Token", IsolatedTestEnvironment.INTERNAL_TOKEN);
        for (HttpMethod method : List.of(HttpMethod.GET, HttpMethod.POST)) {
            var rejected = restTemplate.exchange(
                "/devices",
                method,
                new HttpEntity<>(Map.of("name", "Spoofed", "type", "FRIDGE"), spoofed),
                String.class
            );
            assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }
        HttpHeaders verified = headersFor(owner, "owner@example.invalid");
        AccountResponse account = restTemplate
            .exchange(
                "/accounts/current",
                HttpMethod.GET,
                new HttpEntity<>(verified),
                AccountResponse.class
            )
            .getBody();
        verified.set("X-User-Id", foreign.toString());
        verified.set("X-User-Role", "ADMIN");
        verified.set("X-Account-Id", UUID.randomUUID().toString());
        verified.set("X-Workspace-Role", "OWNER");
        var actual = restTemplate.exchange(
            "/accounts/current",
            HttpMethod.GET,
            new HttpEntity<>(verified),
            AccountResponse.class
        );
        assertThat(actual.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(actual.getBody().id()).isEqualTo(account.id());
        assertThat(actual.getBody().userId()).isEqualTo(owner);
        verified.setBearerAuth("invalid");
        var invalid = restTemplate.exchange(
            "/accounts/current",
            HttpMethod.GET,
            new HttpEntity<>(verified),
            String.class
        );
        assertThat(invalid.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DeviceRepository deviceRepository;

    @Autowired
    private DataSourceRepository dataSourceRepository;

    @MockitoBean
    private DeviceRegistryEventPublisher eventPublisher;

    @MockitoBean
    private DeviceAuditService auditService;

    @MockitoSpyBean
    private SourceRuntimeConfigEventPublisher runtimeEvents;

    @Test
    void sharedTelemetryTemplatesAreOwnerScopedAndPropagateEditsToAssignedType() {
        UUID owner = UUID.randomUUID();
        UUID foreign = UUID.randomUUID();
        var location = createLocation(owner, "Template devices");
        var first = createDevice(owner, location.id(), "Template first");
        var second = createDevice(owner, location.id(), "Template second");
        var firstSource = createDataSource(owner, first.id(), "template-first-" + owner);
        var secondSource = createDataSource(owner, second.id(), "template-second-" + owner);
        var field = Map.of(
            "path",
            "temperatureC",
            "key",
            "temperatureC",
            "label",
            "Temperature",
            "type",
            "number",
            "unit",
            "C",
            "store",
            true,
            "display",
            true
        );
        var edit = Map.of(
            "name",
            "Fridge readings",
            "deviceType",
            "FRIDGE",
            "policy",
            Map.of("fields", List.of(field))
        );
        var created = restTemplate.exchange(
            "/devices/telemetry-templates",
            HttpMethod.POST,
            new HttpEntity<>(edit, headersFor(owner, "template@example.com")),
            TelemetryTemplates.Template.class
        );
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        var template = created.getBody();
        var foreignResult = restTemplate.exchange(
            "/devices/telemetry-templates/assign",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of("templateId", template.id(), "deviceType", "FRIDGE"),
                headersFor(foreign, "foreign@example.com")
            ),
            String.class
        );
        assertThat(foreignResult.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        var assignment = restTemplate.exchange(
            "/devices/telemetry-templates/assign",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of("templateId", template.id(), "deviceType", "FRIDGE"),
                headersFor(owner, "template@example.com")
            ),
            String.class
        );
        assertThat(assignment.getStatusCode()).as(assignment.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(assignment.getBody()).contains("2");
        var editedField = new HashMap<String, Object>(field);
        editedField.put("store", false);
        var update = Map.of(
            "name",
            "Fridge readings",
            "deviceType",
            "FRIDGE",
            "version",
            1,
            "policy",
            Map.of("fields", List.of(editedField))
        );
        var saved = restTemplate.exchange(
            "/devices/telemetry-templates/" + template.id(),
            HttpMethod.PUT,
            new HttpEntity<>(update, headersFor(owner, "template@example.com")),
            String.class
        );
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(
            dataSourceRepository.findById(firstSource.id()).orElseThrow().getMappingJson()
        ).contains("telemetryPolicy", "\"store\":false");
        assertThat(
            dataSourceRepository.findById(secondSource.id()).orElseThrow().getMappingJson()
        ).contains("telemetryPolicy", "\"store\":false");
        var stale = restTemplate.exchange(
            "/devices/telemetry-templates/" + template.id(),
            HttpMethod.PUT,
            new HttpEntity<>(update, headersFor(owner, "template@example.com")),
            String.class
        );
        assertThat(stale.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Autowired
    private DeviceDeletionService deletions;

    @Autowired
    private DeviceDeletionFinalization finalization;

    @Autowired
    private JdbcTemplate deletionJdbc;

    @Test
    void irreversibleDeletionIsOwnerScopedIdempotentAndRevokesSources() {
        UUID owner = UUID.randomUUID();
        var device = createDevice(
            owner,
            createLocation(owner, "Delete location").id(),
            "Delete fixture"
        );
        var source = createDataSource(owner, device.id(), "deletion-" + owner);
        clearInvocations(runtimeEvents);
        var foreign = restTemplate.exchange(
            "/devices/" + device.id() + "/deletion",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of("deleteHistory", false),
                headersFor(UUID.randomUUID(), "foreign@example.invalid")
            ),
            String.class
        );
        assertThat(foreign.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        var request = new HttpEntity<>(
            Map.of("deleteHistory", false),
            headersFor(owner, "owner@example.invalid")
        );
        for (int attempt = 0; attempt < 2; attempt++) {
            var result = restTemplate.exchange(
                "/devices/" + device.id() + "/deletion",
                HttpMethod.POST,
                request,
                String.class
            );
            assertThat(result.getStatusCode()).as(result.getBody()).isEqualTo(HttpStatus.ACCEPTED);
        }
        assertThat(deviceRepository.findById(device.id())).isEmpty();
        assertThat(dataSourceRepository.findById(source.id()).orElseThrow().isEnabled()).isFalse();
        assertThat(
            dataSourceRepository.findById(source.id()).orElseThrow().getIngestionTokenHash()
        ).isNull();
        // Credential revocation and device decommission each publish their new revision;
        // replaying the deletion request must not publish either transition again.
        verify(runtimeEvents, Mockito.times(2)).publish(
            any(UUID.class),
            ArgumentMatchers.argThat(
                value ->
                    value.getId().equals(source.id()) &&
                    value.getStatus() == SourceStatus.REVOKED &&
                    value.getIngestionTokenHash() == null
            )
        );
        assertThat(deletions.retainedAccess(device.id(), owner)).isTrue();
        assertThat(deletions.retainedAccess(device.id(), UUID.randomUUID())).isFalse();
        var changed = restTemplate.exchange(
            "/devices/" + device.id() + "/deletion",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of("deleteHistory", true),
                headersFor(owner, "owner@example.invalid")
            ),
            String.class
        );
        assertThat(changed.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        var enable = restTemplate.exchange(
            "/devices/" + device.id() + "/enable",
            HttpMethod.POST,
            new HttpEntity<>(headersFor(owner, "owner@example.invalid")),
            String.class
        );
        assertThat(enable.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void purgeFinalizationPhysicallyRemovesRegistryAndSources() {
        UUID owner = UUID.randomUUID();
        var device = createDevice(
            owner,
            createLocation(owner, "Purge location").id(),
            "Purge fixture"
        );
        var source = createDataSource(owner, device.id(), "purge-" + owner);
        var result = restTemplate.exchange(
            "/devices/" + device.id() + "/deletion",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of("deleteHistory", true),
                headersFor(owner, "owner@example.invalid")
            ),
            String.class
        );
        assertThat(result.getStatusCode()).as(result.getBody()).isEqualTo(HttpStatus.ACCEPTED);
        finalization.complete(device.id());
        assertThat(
            deletionJdbc.queryForObject(
                "select count(*) from devices where id=?",
                Integer.class,
                device.id()
            )
        ).isZero();
        assertThat(dataSourceRepository.findById(source.id())).isEmpty();
        assertThat(deletions.retainedAccess(device.id(), owner)).isFalse();
    }

    @Test
    void createsAccountImplicitly() {
        ResponseEntity<AccountResponse> response = restTemplate.exchange(
            "/accounts/current",
            HttpMethod.GET,
            new HttpEntity<>(headersFor(UUID.randomUUID(), "account@example.com")),
            AccountResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().userId()).isNotNull();
        assertThat(response.getBody().name()).contains("account@example.com");
        assertThat(response.getBody().status()).isEqualTo(AccountStatus.ACTIVE);
    }

    @Test
    void syncsAccountLifecycleFromInternalContract() {
        UUID userId = UUID.randomUUID();
        ResponseEntity<AccountResponse> created = restTemplate.exchange(
            "/accounts/current",
            HttpMethod.GET,
            new HttpEntity<>(headersFor(userId, "lifecycle-account@example.com")),
            AccountResponse.class
        );

        ResponseEntity<String> disabled = restTemplate.exchange(
            "/internal/accounts/users/" + userId + "/lifecycle",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of("email", "lifecycle-account@example.com", "status", "DISABLED"),
                internalHeaders()
            ),
            String.class
        );
        ResponseEntity<String> currentWhileDisabled = restTemplate.exchange(
            "/accounts/current",
            HttpMethod.GET,
            new HttpEntity<>(headersFor(userId, "lifecycle-account@example.com")),
            String.class
        );
        ResponseEntity<String> reactivated = restTemplate.exchange(
            "/internal/accounts/users/" + userId + "/lifecycle",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of("email", "lifecycle-account@example.com", "status", "ACTIVE"),
                internalHeaders()
            ),
            String.class
        );
        ResponseEntity<AccountResponse> currentAfterReactivate = restTemplate.exchange(
            "/accounts/current",
            HttpMethod.GET,
            new HttpEntity<>(headersFor(userId, "lifecycle-account@example.com")),
            AccountResponse.class
        );

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(disabled.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(disabled.getBody()).contains("\"status\":\"DISABLED\"");
        assertThat(currentWhileDisabled.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(currentWhileDisabled.getBody()).contains("account_inactive");
        assertThat(reactivated.getBody()).contains("\"status\":\"ACTIVE\"");
        assertThat(currentAfterReactivate.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(currentAfterReactivate.getBody().status()).isEqualTo(AccountStatus.ACTIVE);
    }

    @Test
    void createsAndListsLocations() {
        UUID userId = UUID.randomUUID();
        LocationResponse created = createLocation(userId, "Kitchen");

        ResponseEntity<LocationResponse[]> response = restTemplate.exchange(
            "/locations",
            HttpMethod.GET,
            new HttpEntity<>(headersFor(userId, "locations@example.com")),
            LocationResponse[].class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).extracting(LocationResponse::id).contains(created.id());
    }

    @Test
    void filtersAndPagesLocations() {
        UUID userId = UUID.randomUUID();
        LocationResponse kitchen = createLocation(userId, "Kitchen north");
        createLocation(userId, "Garage");

        ResponseEntity<LocationResponse[]> response = restTemplate.exchange(
            "/locations?search=kitchen&limit=1&offset=0",
            HttpMethod.GET,
            new HttpEntity<>(headersFor(userId, "location-filter@example.com")),
            LocationResponse[].class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).hasSize(1);
        assertThat(response.getBody()[0].id()).isEqualTo(kitchen.id());
    }

    @Test
    void storesLocationHierarchyFields() {
        UUID userId = UUID.randomUUID();
        LocationResponse building = createLocation(userId, "HQ");

        ResponseEntity<LocationResponse> response = restTemplate.exchange(
            "/locations",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of(
                    "parentId",
                    building.id().toString(),
                    "name",
                    "Lab 1",
                    "description",
                    "Test lab",
                    "building",
                    "HQ",
                    "floor",
                    "2",
                    "room",
                    "204",
                    "zone",
                    "north",
                    "tags",
                    List.of("hvac", "critical")
                ),
                headersFor(userId, "location-hierarchy@example.com")
            ),
            LocationResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().parentId()).isEqualTo(building.id());
        assertThat(response.getBody().building()).isEqualTo("HQ");
        assertThat(response.getBody().floor()).isEqualTo("2");
        assertThat(response.getBody().room()).isEqualTo("204");
        assertThat(response.getBody().zone()).isEqualTo("north");
        assertThat(response.getBody().tags()).containsExactly("hvac", "critical");
    }

    @Test
    void createsListsAndGetsDevice() {
        UUID userId = UUID.randomUUID();
        LocationResponse location = createLocation(userId, "Kitchen");
        DeviceResponse created = createDevice(userId, location.id(), "Kitchen fridge");

        ResponseEntity<DeviceResponse[]> listResponse = restTemplate.exchange(
            "/devices",
            HttpMethod.GET,
            new HttpEntity<>(headersFor(userId, "devices@example.com")),
            DeviceResponse[].class
        );
        ResponseEntity<String> getResponse = restTemplate.exchange(
            "/devices/" + created.id(),
            HttpMethod.GET,
            new HttpEntity<>(headersFor(userId, "devices@example.com")),
            String.class
        );

        assertThat(listResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listResponse.getBody()).extracting(DeviceResponse::id).contains(created.id());
        assertThat(getResponse.getStatusCode()).as(getResponse.getBody()).isEqualTo(HttpStatus.OK);
        try {
            assertThat(
                objectMapper.readValue(getResponse.getBody(), DeviceResponse.class).type()
            ).isEqualTo("FRIDGE");
        } catch (Exception exception) {
            throw new IllegalStateException("Failed to parse get device response", exception);
        }
    }

    @Test
    void filtersAndPagesDevices() {
        UUID userId = UUID.randomUUID();
        LocationResponse kitchen = createLocation(userId, "Filter kitchen");
        LocationResponse garage = createLocation(userId, "Filter garage");
        DeviceResponse fridge = createDevice(userId, kitchen.id(), "Filter fridge");
        createDevice(userId, garage.id(), "Garage freezer");

        ResponseEntity<DeviceResponse[]> response = restTemplate.exchange(
            "/devices?locationId=" +
                kitchen.id() +
                "&type=FRIDGE&status=ACTIVE&search=fridge&limit=1&offset=0",
            HttpMethod.GET,
            new HttpEntity<>(headersFor(userId, "device-filter@example.com")),
            DeviceResponse[].class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).hasSize(1);
        assertThat(response.getBody()[0].id()).isEqualTo(fridge.id());
    }

    @Test
    void storesDeviceMetadataAndRejectsSecrets() {
        UUID userId = UUID.randomUUID();
        LocationResponse location = createLocation(userId, "Metadata kitchen");

        ResponseEntity<DeviceResponse> created = restTemplate.exchange(
            "/devices",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of(
                    "locationId",
                    location.id().toString(),
                    "name",
                    "Metadata fridge",
                    "type",
                    "FRIDGE",
                    "manufacturer",
                    "Bosch",
                    "model",
                    "Unknown",
                    "metadata",
                    Map.of("vendorSerial", "VC-123")
                ),
                headersFor(userId, "metadata@example.com")
            ),
            DeviceResponse.class
        );
        ResponseEntity<String> secretMetadata = restTemplate.exchange(
            "/devices",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of(
                    "locationId",
                    location.id().toString(),
                    "name",
                    "Secret fridge",
                    "type",
                    "FRIDGE",
                    "metadata",
                    Map.of("token", "do-not-store")
                ),
                headersFor(userId, "metadata@example.com")
            ),
            String.class
        );

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(created.getBody().metadata()).containsEntry("vendorSerial", "VC-123");
        assertThat(secretMetadata.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(secretMetadata.getBody()).contains("metadata must not contain secrets");
    }

    @Test
    void importsAndExportsDevicesAsCsv() {
        UUID userId = UUID.randomUUID();
        LocationResponse location = createLocation(userId, "Import kitchen");
        String csv =
            "name,type,locationId,manufacturer,model\n" +
            "Imported fridge,FRIDGE," +
            location.id() +
            ",Bosch,X1\n" +
            "Imported heater,HEATER,,Acme,H2\n";

        ResponseEntity<String> importResponse = restTemplate.exchange(
            "/devices/imports/csv",
            HttpMethod.POST,
            new HttpEntity<>(csv, textHeadersFor(userId, "import@example.com")),
            String.class
        );
        ResponseEntity<String> exportResponse = restTemplate.exchange(
            "/devices/export.csv",
            HttpMethod.GET,
            new HttpEntity<>(headersFor(userId, "import@example.com")),
            String.class
        );
        ResponseEntity<String> invalidImport = restTemplate.exchange(
            "/devices/imports/csv",
            HttpMethod.POST,
            new HttpEntity<>(
                "name,type\nBroken,NOPE\n",
                textHeadersFor(userId, "import@example.com")
            ),
            String.class
        );

        assertThat(importResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(importResponse.getBody()).contains("\"importedCount\":2");
        assertThat(exportResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(exportResponse.getBody()).contains("Imported fridge");
        assertThat(exportResponse.getBody()).contains("Imported heater");
        assertThat(invalidImport.getBody()).contains("\"importedCount\":0");
        assertThat(invalidImport.getBody()).contains("Unknown device type");
    }

    @Test
    void importsAndExportsDataSourcesAsCsv() {
        UUID userId = UUID.randomUUID();
        LocationResponse location = createLocation(userId, "Source import lab");
        DeviceResponse device = createDevice(userId, location.id(), "Source import device");
        String csv =
            "externalId,sourceType,protocol\n" +
            "plug-import-001,SMART_PLUG,REST\n" +
            "mqtt-import-001,MQTT,MQTT\n";

        ResponseEntity<String> importResponse = restTemplate.exchange(
            "/devices/" + device.id() + "/data-sources/imports/csv",
            HttpMethod.POST,
            new HttpEntity<>(csv, textHeadersFor(userId, "source-import@example.com")),
            String.class
        );
        ResponseEntity<String> exportResponse = restTemplate.exchange(
            "/devices/" + device.id() + "/data-sources/export.csv",
            HttpMethod.GET,
            new HttpEntity<>(headersFor(userId, "source-import@example.com")),
            String.class
        );
        ResponseEntity<String> invalidImport = restTemplate.exchange(
            "/devices/" + device.id() + "/data-sources/imports/csv",
            HttpMethod.POST,
            new HttpEntity<>(
                "externalId,sourceType,protocol\nbad source,NOPE,REST\n",
                textHeadersFor(userId, "source-import@example.com")
            ),
            String.class
        );

        assertThat(importResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(importResponse.getBody()).contains("\"importedCount\":2");
        assertThat(exportResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(exportResponse.getBody()).contains("plug-import-001");
        assertThat(exportResponse.getBody()).contains("mqtt-import-001");
        assertThat(invalidImport.getBody()).contains("\"importedCount\":0");
        assertThat(invalidImport.getBody()).contains("unsupported characters");
    }

    @Test
    void cannotAccessForeignDevice() {
        UUID ownerId = UUID.randomUUID();
        UUID foreignUserId = UUID.randomUUID();
        LocationResponse location = createLocation(ownerId, "Owner kitchen");
        DeviceResponse device = createDevice(ownerId, location.id(), "Owner fridge");

        ResponseEntity<String> response = restTemplate.exchange(
            "/devices/" + device.id(),
            HttpMethod.GET,
            new HttpEntity<>(headersFor(foreignUserId, "foreign@example.com")),
            String.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).contains("not_found");
    }

    @Test
    void managesDeviceLifecycleAndBlocksDisabledDeviceIngestionLookup() {
        UUID userId = UUID.randomUUID();
        LocationResponse location = createLocation(userId, "Lifecycle kitchen");
        DeviceResponse device = createDevice(userId, location.id(), "Lifecycle fridge");
        createDataSource(userId, device.id(), "plug-lifecycle-001");

        ResponseEntity<String> activeLookup = restTemplate.exchange(
            "/internal/devices/" + device.id() + "/data-sources/plug-lifecycle-001/exists",
            HttpMethod.GET,
            new HttpEntity<>(internalHeaders()),
            String.class
        );
        ResponseEntity<DeviceResponse> disabled = restTemplate.exchange(
            "/devices/" + device.id() + "/disable",
            HttpMethod.POST,
            new HttpEntity<>(headersFor(userId, "lifecycle@example.com")),
            DeviceResponse.class
        );
        ResponseEntity<String> disabledLookup = restTemplate.exchange(
            "/internal/devices/" + device.id() + "/data-sources/plug-lifecycle-001/exists",
            HttpMethod.GET,
            new HttpEntity<>(internalHeaders()),
            String.class
        );
        ResponseEntity<DeviceResponse> enabled = restTemplate.exchange(
            "/devices/" + device.id() + "/enable",
            HttpMethod.POST,
            new HttpEntity<>(headersFor(userId, "lifecycle@example.com")),
            DeviceResponse.class
        );
        ResponseEntity<DeviceResponse> decommissioned = restTemplate.exchange(
            "/devices/" + device.id() + "/decommission",
            HttpMethod.POST,
            new HttpEntity<>(headersFor(userId, "lifecycle@example.com")),
            DeviceResponse.class
        );
        ResponseEntity<String> enableAfterDecommission = restTemplate.exchange(
            "/devices/" + device.id() + "/enable",
            HttpMethod.POST,
            new HttpEntity<>(headersFor(userId, "lifecycle@example.com")),
            String.class
        );

        assertThat(activeLookup.getBody()).contains("\"exists\":true");
        assertThat(disabled.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(disabled.getBody().status()).isEqualTo(DeviceStatus.DISABLED);
        assertThat(disabledLookup.getBody()).contains("\"exists\":false");
        assertThat(enabled.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(enabled.getBody().status()).isEqualTo(DeviceStatus.ACTIVE);
        assertThat(decommissioned.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(decommissioned.getBody().status()).isEqualTo(DeviceStatus.DECOMMISSIONED);
        assertThat(enableAfterDecommission.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void managesMaintenanceWindowsAndExposesInternalChanges() {
        UUID userId = UUID.randomUUID();
        LocationResponse location = createLocation(userId, "Maintenance lab");
        DeviceResponse device = createDevice(userId, location.id(), "Maintenance fridge");
        Instant startAt = Instant.now().plusSeconds(3600);
        Instant endAt = startAt.plusSeconds(7200);

        ResponseEntity<MaintenanceWindowResponse> created = restTemplate.exchange(
            "/devices/" + device.id() + "/maintenance-windows",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of(
                    "title",
                    "Sensor replacement",
                    "description",
                    "Technician visit",
                    "startAt",
                    startAt.toString(),
                    "endAt",
                    endAt.toString(),
                    "suppressAlerts",
                    true,
                    "excludeFromAnalytics",
                    true,
                    "excludeFromMl",
                    true
                ),
                headersFor(userId, "maintenance@example.com")
            ),
            MaintenanceWindowResponse.class
        );

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(created.getBody()).isNotNull();
        assertThat(created.getBody().status()).isEqualTo(MaintenanceStatus.SCHEDULED);
        assertThat(created.getBody().version()).isEqualTo(1);

        ResponseEntity<MaintenanceWindowResponse[]> list = restTemplate.exchange(
            "/devices/" +
                device.id() +
                "/maintenance-windows?from=" +
                startAt.minusSeconds(60) +
                "&to=" +
                endAt.plusSeconds(60),
            HttpMethod.GET,
            new HttpEntity<>(headersFor(userId, "maintenance@example.com")),
            MaintenanceWindowResponse[].class
        );
        assertThat(list.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(list.getBody())
            .extracting(MaintenanceWindowResponse::id)
            .contains(created.getBody().id());

        ResponseEntity<MaintenanceWindowResponse[]> unboundedList = restTemplate.exchange(
            "/devices/" + device.id() + "/maintenance-windows",
            HttpMethod.GET,
            new HttpEntity<>(headersFor(userId, "maintenance@example.com")),
            MaintenanceWindowResponse[].class
        );
        assertThat(unboundedList.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(unboundedList.getBody())
            .extracting(MaintenanceWindowResponse::id)
            .contains(created.getBody().id());

        ResponseEntity<MaintenanceWindowResponse> updated = restTemplate.exchange(
            "/devices/" + device.id() + "/maintenance-windows/" + created.getBody().id(),
            HttpMethod.PATCH,
            new HttpEntity<>(
                Map.of(
                    "title",
                    "Sensor and cable replacement",
                    "startAt",
                    startAt.plusSeconds(300).toString(),
                    "endAt",
                    endAt.plusSeconds(300).toString(),
                    "suppressAlerts",
                    false,
                    "excludeFromAnalytics",
                    true,
                    "excludeFromMl",
                    true
                ),
                headersFor(userId, "maintenance@example.com")
            ),
            MaintenanceWindowResponse.class
        );
        assertThat(updated.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(updated.getBody().title()).isEqualTo("Sensor and cable replacement");
        assertThat(updated.getBody().suppressAlerts()).isFalse();
        assertThat(updated.getBody().version()).isEqualTo(2);

        ResponseEntity<MaintenanceWindowResponse[]> internalList = restTemplate.exchange(
            "/internal/devices/" +
                device.id() +
                "/maintenance-windows?from=" +
                startAt +
                "&to=" +
                endAt.plusSeconds(600),
            HttpMethod.GET,
            new HttpEntity<>(internalHeaders()),
            MaintenanceWindowResponse[].class
        );
        assertThat(internalList.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(internalList.getBody())
            .extracting(MaintenanceWindowResponse::id)
            .contains(created.getBody().id());

        ResponseEntity<MaintenanceWindowResponse> cancelled = restTemplate.exchange(
            "/devices/" +
                device.id() +
                "/maintenance-windows/" +
                created.getBody().id() +
                "/cancel",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of("reason", "Work postponed"),
                headersFor(userId, "maintenance@example.com")
            ),
            MaintenanceWindowResponse.class
        );
        assertThat(cancelled.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(cancelled.getBody().status()).isEqualTo(MaintenanceStatus.CANCELLED);
        assertThat(cancelled.getBody().version()).isEqualTo(3);

        ResponseEntity<MaintenanceWindowResponse[]> changes = restTemplate.exchange(
            "/internal/maintenance-windows/changes?updatedAfter=1970-01-01T00:00:00Z",
            HttpMethod.GET,
            new HttpEntity<>(internalHeaders()),
            MaintenanceWindowResponse[].class
        );
        assertThat(changes.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(changes.getBody())
            .extracting(MaintenanceWindowResponse::id)
            .contains(created.getBody().id());
    }

    @Test
    void rejectsMaintenanceWindowForDecommissionedDevice() {
        UUID userId = UUID.randomUUID();
        LocationResponse location = createLocation(userId, "Decommissioned maintenance lab");
        DeviceResponse device = createDevice(
            userId,
            location.id(),
            "Decommissioned maintenance fridge"
        );
        restTemplate.exchange(
            "/devices/" + device.id() + "/decommission",
            HttpMethod.POST,
            new HttpEntity<>(headersFor(userId, "maintenance-decommissioned@example.com")),
            DeviceResponse.class
        );

        ResponseEntity<String> response = restTemplate.exchange(
            "/devices/" + device.id() + "/maintenance-windows",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of(
                    "title",
                    "Invalid work",
                    "startAt",
                    Instant.now().plusSeconds(60).toString(),
                    "endAt",
                    Instant.now().plusSeconds(3600).toString()
                ),
                headersFor(userId, "maintenance-decommissioned@example.com")
            ),
            String.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains(
            "Decommissioned devices cannot receive maintenance windows"
        );
    }

    @Test
    void managesMultiDeviceMaintenanceOperations() {
        UUID userId = UUID.randomUUID();
        LocationResponse location = createLocation(userId, "Maintenance calendar lab");
        DeviceResponse firstDevice = createDevice(userId, location.id(), "Calendar fridge");
        DeviceResponse secondDevice = createDevice(userId, location.id(), "Calendar pump");
        Instant startAt = Instant.now().plusSeconds(3600);
        Instant endAt = startAt.plusSeconds(7200);

        ResponseEntity<MaintenanceOperationResponse> created = restTemplate.exchange(
            "/maintenance-operations",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of(
                    "title",
                    "Batch firmware upgrade",
                    "description",
                    "Calendar operation",
                    "deviceIds",
                    List.of(firstDevice.id().toString(), secondDevice.id().toString()),
                    "startAt",
                    startAt.toString(),
                    "endAt",
                    endAt.toString(),
                    "suppressAlerts",
                    true,
                    "excludeFromAnalytics",
                    true,
                    "excludeFromMl",
                    true
                ),
                headersFor(userId, "maintenance-calendar@example.com")
            ),
            MaintenanceOperationResponse.class
        );

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(created.getBody()).isNotNull();
        assertThat(created.getBody().status()).isEqualTo(MaintenanceStatus.SCHEDULED);
        assertThat(created.getBody().devices()).hasSize(2);
        assertThat(created.getBody().devices())
            .extracting(device -> device.deviceId())
            .containsExactlyInAnyOrder(firstDevice.id(), secondDevice.id());

        ResponseEntity<MaintenanceOperationResponse[]> list = restTemplate.exchange(
            "/maintenance-operations?from=" +
                startAt.minusSeconds(60) +
                "&to=" +
                endAt.plusSeconds(60),
            HttpMethod.GET,
            new HttpEntity<>(headersFor(userId, "maintenance-calendar@example.com")),
            MaintenanceOperationResponse[].class
        );
        assertThat(list.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(list.getBody())
            .extracting(MaintenanceOperationResponse::id)
            .contains(created.getBody().id());

        ResponseEntity<MaintenanceWindowResponse[]> firstWindows = restTemplate.exchange(
            "/devices/" + firstDevice.id() + "/maintenance-windows",
            HttpMethod.GET,
            new HttpEntity<>(headersFor(userId, "maintenance-calendar@example.com")),
            MaintenanceWindowResponse[].class
        );
        assertThat(firstWindows.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(firstWindows.getBody())
            .extracting(MaintenanceWindowResponse::operationId)
            .contains(created.getBody().id());

        ResponseEntity<MaintenanceOperationResponse> updated = restTemplate.exchange(
            "/maintenance-operations/" + created.getBody().id(),
            HttpMethod.PATCH,
            new HttpEntity<>(
                Map.of(
                    "title",
                    "Updated batch firmware upgrade",
                    "description",
                    "Calendar operation updated",
                    "deviceIds",
                    List.of(firstDevice.id().toString()),
                    "startAt",
                    startAt.plusSeconds(300).toString(),
                    "endAt",
                    endAt.plusSeconds(300).toString(),
                    "suppressAlerts",
                    true,
                    "excludeFromAnalytics",
                    false,
                    "excludeFromMl",
                    true
                ),
                headersFor(userId, "maintenance-calendar@example.com")
            ),
            MaintenanceOperationResponse.class
        );
        assertThat(updated.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(updated.getBody().devices())
            .extracting(device -> device.deviceId())
            .contains(firstDevice.id());
        assertThat(updated.getBody().version()).isEqualTo(2);

        ResponseEntity<MaintenanceOperationResponse> cancelled = restTemplate.exchange(
            "/maintenance-operations/" + created.getBody().id() + "/cancel",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of("reason", "Calendar operation cancelled"),
                headersFor(userId, "maintenance-calendar@example.com")
            ),
            MaintenanceOperationResponse.class
        );
        assertThat(cancelled.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(cancelled.getBody().status()).isEqualTo(MaintenanceStatus.CANCELLED);

        ResponseEntity<MaintenanceOperationResponse> active = restTemplate.exchange(
            "/maintenance-operations",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of(
                    "title",
                    "Active operation",
                    "deviceIds",
                    List.of(firstDevice.id().toString(), secondDevice.id().toString()),
                    "startAt",
                    Instant.now().minusSeconds(60).toString(),
                    "endAt",
                    Instant.now().plusSeconds(3600).toString(),
                    "suppressAlerts",
                    true,
                    "excludeFromAnalytics",
                    true,
                    "excludeFromMl",
                    true
                ),
                headersFor(userId, "maintenance-calendar@example.com")
            ),
            MaintenanceOperationResponse.class
        );
        assertThat(active.getBody().status()).isEqualTo(MaintenanceStatus.ACTIVE);

        ResponseEntity<MaintenanceOperationResponse> finished = restTemplate.exchange(
            "/maintenance-operations/" + active.getBody().id() + "/finish-now",
            HttpMethod.POST,
            new HttpEntity<>(headersFor(userId, "maintenance-calendar@example.com")),
            MaintenanceOperationResponse.class
        );
        assertThat(finished.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(finished.getBody().status()).isEqualTo(MaintenanceStatus.FINISHED);
    }

    @Test
    void resourceGrantHttpRejectsMalformedDomainFieldsAndActionQueriesBeforeAuthorityReads() {
        UUID user = UUID.randomUUID();
        UUID workspace = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        var headers = headersFor(user, "resource-wire@example.invalid");
        Map<String, Object> valid = Map.of(
            "accountId",
            account.toString(),
            "subjectId",
            user.toString(),
            "subjectKind",
            "USER",
            "scopeKind",
            "DEVICE",
            "action",
            "telemetry.read",
            "resourceId",
            UUID.randomUUID().toString()
        );
        Map<String, String> foreign = Map.of(
            "subjectKind",
            "MEMBER",
            "scopeKind",
            "ALL",
            "action",
            "TELEMETRY_READ"
        );
        for (String field : foreign.keySet()) {
            for (Object invalid : List.of(0, 1, true, "0", "UNSUPPORTED", foreign.get(field))) {
                var grant = new HashMap<>(valid);
                grant.put(field, invalid);
                var rejected = restTemplate.exchange(
                    "/workspaces/" + workspace + "/resource-grants",
                    HttpMethod.POST,
                    new HttpEntity<>(Map.of("grant", grant, "reviewed", true), headers),
                    String.class
                );
                assertThat(rejected.getStatusCode())
                    .as("grant %s=%s", field, invalid)
                    .isEqualTo(HttpStatus.BAD_REQUEST);
            }
        }
        var internalHeaders = new HttpHeaders();
        internalHeaders.set("X-Internal-Service-Token", IsolatedTestEnvironment.INTERNAL_TOKEN);
        for (String invalid : List.of("0", "true", "ADMIN", "TELEMETRY_READ", "unknown.read")) {
            var rejected = restTemplate.exchange(
                "/internal/workspaces/" +
                    workspace +
                    "/resource-access?accountId=" +
                    account +
                    "&userId=" +
                    user +
                    "&action=" +
                    invalid,
                HttpMethod.GET,
                new HttpEntity<>(internalHeaders),
                String.class
            );
            assertThat(rejected.getStatusCode())
                .as("resource action %s", invalid)
                .isEqualTo(HttpStatus.BAD_REQUEST);
        }
    }

    @Test
    void outcomeWritesRejectUnknownAndNonTextualDomainValuesWithoutChangingTheRecord() {
        UUID user = UUID.randomUUID();
        var device = createDevice(
            user,
            createLocation(user, "Outcome contract location").id(),
            "Outcome contract device"
        );
        var window = createAuditWindow(user, device.id(), Instant.now());
        var headers = headersFor(user, "outcome-contract@example.invalid");
        Map<String, Object> valid = Map.of(
            "deviceId",
            device.id().toString(),
            "observedAt",
            Instant.now().toString(),
            "outcomeType",
            "INSPECTION_NORMAL"
        );
        String createPath = "/maintenance-operations/" + window.operationId() + "/outcomes";
        var created = restTemplate.exchange(
            createPath,
            HttpMethod.POST,
            new HttpEntity<>(valid, headers),
            MaintenanceOutcomeResponse.class
        );
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        var original = created.getBody();
        assertThat(original).isNotNull();
        assertThat(original.source()).isEqualTo(MaintenanceOutcomeSource.OPERATOR);
        assertThat(original.severity()).isNull();
        double expectedDefaultConfidence = 1.0;
        assertThat(original.confidence()).isEqualTo(expectedDefaultConfidence);
        String updatePath = "/maintenance-outcomes/" + original.id();
        original = restTemplate
            .exchange(
                updatePath,
                HttpMethod.GET,
                new HttpEntity<>(headers),
                MaintenanceOutcomeResponse.class
            )
            .getBody();
        assertThat(original).isNotNull();
        Map<String, String> foreignDomainValues = Map.of(
            "outcomeType",
            "NORMAL",
            "severity",
            "WARNING",
            "source",
            "USER"
        );
        for (String field : foreignDomainValues.keySet()) {
            for (Object invalid : List.of(
                0,
                1,
                true,
                "0",
                "UNSUPPORTED",
                foreignDomainValues.get(field)
            )) {
                var body = new HashMap<>(valid);
                body.put(field, invalid);
                for (HttpMethod method : List.of(HttpMethod.POST, HttpMethod.PATCH)) {
                    var rejected = restTemplate.exchange(
                        method == HttpMethod.POST ? createPath : updatePath,
                        method,
                        new HttpEntity<>(body, headers),
                        String.class
                    );
                    assertThat(rejected.getStatusCode())
                        .as("%s %s=%s", method, field, invalid)
                        .isEqualTo(HttpStatus.BAD_REQUEST);
                }
            }
        }
        var unchanged = restTemplate.exchange(
            updatePath,
            HttpMethod.GET,
            new HttpEntity<>(headers),
            MaintenanceOutcomeResponse.class
        );
        assertThat(unchanged.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(unchanged.getBody()).isEqualTo(original);
        var listed = restTemplate.exchange(
            createPath,
            HttpMethod.GET,
            new HttpEntity<>(headers),
            MaintenanceOutcomeResponse[].class
        );
        assertThat(listed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listed.getBody()).containsExactly(original);
    }

    @Test
    void managesMaintenanceOutcomesAndExposesInternalChanges() {
        UUID userId = UUID.randomUUID();
        UUID foreignUserId = UUID.randomUUID();
        LocationResponse location = createLocation(userId, "Outcome lab");
        DeviceResponse device = createDevice(userId, location.id(), "Outcome fridge");
        Instant startAt = Instant.now().minusSeconds(3600);
        Instant endAt = Instant.now().plusSeconds(3600);

        ResponseEntity<MaintenanceOperationResponse> operation = restTemplate.exchange(
            "/maintenance-operations",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of(
                    "title",
                    "Compressor repair",
                    "deviceIds",
                    List.of(device.id().toString()),
                    "startAt",
                    startAt.toString(),
                    "endAt",
                    endAt.toString()
                ),
                headersFor(userId, "maintenance-outcome@example.com")
            ),
            MaintenanceOperationResponse.class
        );
        assertThat(operation.getStatusCode()).isEqualTo(HttpStatus.OK);
        UUID operationId = operation.getBody().id();
        UUID windowId = operation.getBody().devices().get(0).windowId();

        ResponseEntity<MaintenanceOutcomeResponse> created = restTemplate.exchange(
            "/maintenance-operations/" + operationId + "/outcomes",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.ofEntries(
                    Map.entry("deviceId", device.id().toString()),
                    Map.entry("maintenanceWindowId", windowId.toString()),
                    Map.entry("observedAt", startAt.plusSeconds(1200).toString()),
                    Map.entry("resolvedAt", startAt.plusSeconds(2400).toString()),
                    Map.entry("outcomeType", "CONFIRMED_FAILURE"),
                    Map.entry("failureMode", "COMPRESSOR_OVERHEAT"),
                    Map.entry("component", "compressor"),
                    Map.entry("severity", "HIGH"),
                    Map.entry("downtimeMinutes", 45),
                    Map.entry("technicianNotes", "Compressor replaced"),
                    Map.entry("source", "TECHNICIAN"),
                    Map.entry("confidence", 0.95)
                ),
                headersFor(userId, "maintenance-outcome@example.com")
            ),
            MaintenanceOutcomeResponse.class
        );
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(created.getBody()).isNotNull();
        assertThat(created.getBody().operationId()).isEqualTo(operationId);
        assertThat(created.getBody().deviceId()).isEqualTo(device.id());
        assertThat(created.getBody().outcomeType()).isEqualTo(
            MaintenanceOutcomeType.CONFIRMED_FAILURE
        );
        assertThat(created.getBody().source().name()).isEqualTo("TECHNICIAN");
        assertThat(created.getBody().createdBy()).isEqualTo(userId);
        assertThat(created.getBody().updatedBy()).isEqualTo(userId);
        assertThat(created.getBody().version()).isEqualTo(1);

        ResponseEntity<MaintenanceOutcomeResponse[]> listed = restTemplate.exchange(
            "/maintenance-operations/" + operationId + "/outcomes",
            HttpMethod.GET,
            new HttpEntity<>(headersFor(userId, "maintenance-outcome@example.com")),
            MaintenanceOutcomeResponse[].class
        );
        assertThat(listed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listed.getBody())
            .extracting(MaintenanceOutcomeResponse::id)
            .contains(created.getBody().id());

        ResponseEntity<MaintenanceOutcomeResponse> updated = restTemplate.exchange(
            "/maintenance-outcomes/" + created.getBody().id(),
            HttpMethod.PATCH,
            new HttpEntity<>(
                Map.of(
                    "deviceId",
                    device.id().toString(),
                    "maintenanceWindowId",
                    windowId.toString(),
                    "observedAt",
                    startAt.plusSeconds(1200).toString(),
                    "resolvedAt",
                    startAt.plusSeconds(2500).toString(),
                    "outcomeType",
                    "CORRECTIVE_MAINTENANCE",
                    "component",
                    "compressor",
                    "severity",
                    "MEDIUM",
                    "downtimeMinutes",
                    50,
                    "source",
                    "OPERATOR",
                    "confidence",
                    0.9
                ),
                headersFor(userId, "maintenance-outcome@example.com")
            ),
            MaintenanceOutcomeResponse.class
        );
        assertThat(updated.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(updated.getBody().outcomeType()).isEqualTo(
            MaintenanceOutcomeType.CORRECTIVE_MAINTENANCE
        );
        assertThat(updated.getBody().version()).isEqualTo(2);

        ResponseEntity<MaintenanceOutcomeResponse[]> changes = restTemplate.exchange(
            "/internal/maintenance-outcomes/changes?updatedAfter=1970-01-01T00:00:00Z",
            HttpMethod.GET,
            new HttpEntity<>(internalHeaders()),
            MaintenanceOutcomeResponse[].class
        );
        assertThat(changes.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(changes.getBody())
            .extracting(MaintenanceOutcomeResponse::id)
            .contains(created.getBody().id());

        ResponseEntity<String> invalid = restTemplate.exchange(
            "/maintenance-operations/" + operationId + "/outcomes",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of(
                    "deviceId",
                    device.id().toString(),
                    "observedAt",
                    endAt.toString(),
                    "resolvedAt",
                    startAt.toString(),
                    "outcomeType",
                    "INSPECTION_NORMAL"
                ),
                headersFor(userId, "maintenance-outcome@example.com")
            ),
            String.class
        );
        assertThat(invalid.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        ResponseEntity<String> foreign = restTemplate.exchange(
            "/maintenance-outcomes/" + created.getBody().id(),
            HttpMethod.GET,
            new HttpEntity<>(headersFor(foreignUserId, "foreign-outcome@example.com")),
            String.class
        );
        assertThat(foreign.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void accountDeletionDecommissionsDevicesAndRevokesSources() {
        UUID userId = UUID.randomUUID();
        LocationResponse location = createLocation(userId, "Account lifecycle kitchen");
        DeviceResponse device = createDevice(userId, location.id(), "Account lifecycle fridge");
        DataSourceResponse dataSource = createDataSource(
            userId,
            device.id(),
            "plug-account-lifecycle-001"
        );
        restTemplate.exchange(
            "/devices/" + device.id() + "/data-sources/" + dataSource.id() + "/token",
            HttpMethod.POST,
            new HttpEntity<>(headersFor(userId, "account-lifecycle@example.com")),
            SourceTokenResponse.class
        );

        ResponseEntity<String> activeLookup = restTemplate.exchange(
            "/internal/devices/" + device.id() + "/data-sources/plug-account-lifecycle-001/exists",
            HttpMethod.GET,
            new HttpEntity<>(internalHeaders()),
            String.class
        );
        ResponseEntity<String> deletedAccount = restTemplate.exchange(
            "/internal/accounts/users/" + userId + "/lifecycle",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of("email", "account-lifecycle@example.com", "status", "DELETED"),
                internalHeaders()
            ),
            String.class
        );
        ResponseEntity<String> deletedLookup = restTemplate.exchange(
            "/internal/devices/" + device.id() + "/data-sources/plug-account-lifecycle-001/exists",
            HttpMethod.GET,
            new HttpEntity<>(internalHeaders()),
            String.class
        );

        assertThat(activeLookup.getBody()).contains("\"exists\":true");
        assertThat(deletedAccount.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(deletedAccount.getBody()).contains("\"status\":\"DELETED\"");
        assertThat(deletedLookup.getBody()).contains("\"exists\":false");
        assertThat(
            deviceRepository.findById(device.id()).orElseThrow().getStatus().name()
        ).isEqualTo("DECOMMISSIONED");
        assertThat(dataSourceRepository.findById(dataSource.id()).orElseThrow()).satisfies(
            source -> {
                assertThat(source.isEnabled()).isFalse();
                assertThat(source.getStatus().name()).isEqualTo("REVOKED");
                assertThat(source.getTokenRevokedAt()).isNotNull();
            }
        );
    }

    @Test
    void publishesRegistryEventsForDeviceDomainChanges() {
        UUID userId = UUID.randomUUID();
        LocationResponse location = createLocation(userId, "Event kitchen");
        DeviceResponse device = createDevice(userId, location.id(), "Event fridge");
        DataSourceResponse dataSource = createDataSource(userId, device.id(), "plug-events-001");
        clearInvocations(eventPublisher);
        clearInvocations(auditService);

        restTemplate.exchange(
            "/locations/" + location.id(),
            HttpMethod.PATCH,
            new HttpEntity<>(
                Map.of("name", "Event kitchen updated"),
                headersFor(userId, "events@example.com")
            ),
            LocationResponse.class
        );
        restTemplate.exchange(
            "/devices/" + device.id() + "/disable",
            HttpMethod.POST,
            new HttpEntity<>(headersFor(userId, "events@example.com")),
            DeviceResponse.class
        );
        restTemplate.exchange(
            "/devices/" + device.id() + "/data-sources/" + dataSource.id(),
            HttpMethod.DELETE,
            new HttpEntity<>(headersFor(userId, "events@example.com")),
            Void.class
        );
        ResponseEntity<SensorResponse> sensor = restTemplate.exchange(
            "/devices/" + device.id() + "/sensors",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of(
                    "name",
                    "Event sensor",
                    "type",
                    "TEMPERATURE",
                    "metricMapping",
                    "temperature"
                ),
                headersFor(userId, "events@example.com")
            ),
            SensorResponse.class
        );
        restTemplate.exchange(
            "/devices/" + device.id() + "/analytics-config",
            HttpMethod.PATCH,
            new HttpEntity<>(
                Map.of("enabled", false, "config", Map.of()),
                headersFor(userId, "events@example.com")
            ),
            DeviceAnalyticsConfigResponse.class
        );

        assertThat(sensor.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(eventPublisher).publish(
            eq(RegistryResource.LOCATION),
            eq(RegistryAction.UPDATED),
            any(),
            eq(null),
            eq(location.id()),
            eq(null)
        );
        verify(eventPublisher).publish(
            eq(RegistryResource.DEVICE),
            eq(RegistryAction.STATUS_CHANGED),
            any(),
            eq(device.id()),
            eq(device.id()),
            eq("DISABLED")
        );
        verify(eventPublisher).publish(
            eq(RegistryResource.DATA_SOURCE),
            eq(RegistryAction.DISABLED),
            any(),
            eq(device.id()),
            eq(dataSource.id()),
            eq("DISABLED")
        );
        verify(eventPublisher).publish(
            eq(RegistryResource.SENSOR),
            eq(RegistryAction.CREATED),
            any(),
            eq(device.id()),
            eq(sensor.getBody().id()),
            eq(null)
        );
        verify(eventPublisher).publish(
            eq(RegistryResource.ANALYTICS_CONFIG),
            eq(RegistryAction.UPDATED),
            any(),
            eq(device.id()),
            any(),
            eq("DISABLED")
        );
        verify(auditService).record(
            any(),
            any(),
            eq(AuditedAction.LOCATION_UPDATED),
            eq(location.id())
        );
        verify(auditService).record(
            any(),
            any(),
            eq(AuditedAction.DEVICE_STATUS_CHANGED),
            eq(device.id())
        );
        verify(auditService).record(
            any(),
            any(),
            eq(AuditedAction.DATA_SOURCE_DISABLED),
            eq(dataSource.id())
        );
        verify(auditService).record(
            any(),
            any(),
            eq(AuditedAction.SENSOR_CREATED),
            eq(sensor.getBody().id())
        );
        verify(auditService).record(
            any(),
            any(),
            eq(AuditedAction.ANALYTICS_CONFIG_UPDATED),
            any()
        );
    }

    @Test
    void createsDataSource() {
        UUID userId = UUID.randomUUID();
        LocationResponse location = createLocation(userId, "Kitchen");
        DeviceResponse device = createDevice(userId, location.id(), "Kitchen fridge");

        ResponseEntity<DataSourceResponse> response = restTemplate.exchange(
            "/devices/" + device.id() + "/data-sources",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of("sourceType", "SMART_PLUG", "protocol", "REST", "externalId", "plug-001"),
                headersFor(userId, "datasource@example.com")
            ),
            DataSourceResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().deviceId()).isEqualTo(device.id());
        assertThat(response.getBody().externalId()).isEqualTo("plug-001");
    }

    @Test
    void validatesDataSourceSourceIdFormat() {
        UUID userId = UUID.randomUUID();
        LocationResponse location = createLocation(userId, "Validation kitchen");
        DeviceResponse device = createDevice(userId, location.id(), "Validation fridge");

        ResponseEntity<String> response = restTemplate.exchange(
            "/devices/" + device.id() + "/data-sources",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of(
                    "sourceType",
                    "SMART_PLUG",
                    "protocol",
                    "REST",
                    "externalId",
                    "bad source id"
                ),
                headersFor(userId, "validation@example.com")
            ),
            String.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("validation_failed");
    }

    @Test
    void listsGetsUpdatesAndDisablesDataSourceForOwnedDeviceOnly() {
        UUID ownerId = UUID.randomUUID();
        UUID foreignId = UUID.randomUUID();
        LocationResponse location = createLocation(ownerId, "Source kitchen");
        DeviceResponse device = createDevice(ownerId, location.id(), "Source fridge");
        DataSourceResponse dataSource = createDataSource(ownerId, device.id(), "plug-api-001");

        ResponseEntity<DataSourceResponse[]> listResponse = restTemplate.exchange(
            "/devices/" + device.id() + "/data-sources",
            HttpMethod.GET,
            new HttpEntity<>(headersFor(ownerId, "owner-source@example.com")),
            DataSourceResponse[].class
        );
        ResponseEntity<DataSourceResponse> getResponse = restTemplate.exchange(
            "/devices/" + device.id() + "/data-sources/" + dataSource.id(),
            HttpMethod.GET,
            new HttpEntity<>(headersFor(ownerId, "owner-source@example.com")),
            DataSourceResponse.class
        );
        ResponseEntity<DataSourceResponse> updateResponse = restTemplate.exchange(
            "/devices/" + device.id() + "/data-sources/" + dataSource.id(),
            HttpMethod.PATCH,
            new HttpEntity<>(
                Map.of("sourceType", "SENSOR", "protocol", "MQTT", "externalId", "plug-api-002"),
                headersFor(ownerId, "owner-source@example.com")
            ),
            DataSourceResponse.class
        );
        ResponseEntity<String> foreignGet = restTemplate.exchange(
            "/devices/" + device.id() + "/data-sources/" + dataSource.id(),
            HttpMethod.GET,
            new HttpEntity<>(headersFor(foreignId, "foreign-source@example.com")),
            String.class
        );
        ResponseEntity<Void> disableResponse = restTemplate.exchange(
            "/devices/" + device.id() + "/data-sources/" + dataSource.id(),
            HttpMethod.DELETE,
            new HttpEntity<>(headersFor(ownerId, "owner-source@example.com")),
            Void.class
        );
        ResponseEntity<String> internalResponse = restTemplate.exchange(
            "/internal/data-sources/" + dataSource.id(),
            HttpMethod.GET,
            new HttpEntity<>(internalHeaders()),
            String.class
        );

        assertThat(listResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listResponse.getBody())
            .extracting(DataSourceResponse::id)
            .contains(dataSource.id());
        assertThat(getResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(getResponse.getBody().externalId()).isEqualTo("plug-api-001");
        assertThat(updateResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(updateResponse.getBody().sourceType()).isEqualTo("SENSOR");
        assertThat(updateResponse.getBody().protocol()).isEqualTo("MQTT");
        assertThat(updateResponse.getBody().externalId()).isEqualTo("plug-api-002");
        assertThat(foreignGet.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(disableResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(internalResponse.getBody()).contains("\"status\":\"DISABLED\"");
    }

    @Test
    void internalDataSourceEndpointsRequireServiceTokenAndExposeTokenHash() {
        UUID userId = UUID.randomUUID();
        LocationResponse location = createLocation(userId, "Kitchen");
        DeviceResponse device = createDevice(userId, location.id(), "Kitchen fridge");
        DataSourceResponse dataSource = createDataSource(userId, device.id(), "plug-secure-001");

        ResponseEntity<SourceTokenResponse> tokenResponse = restTemplate.exchange(
            "/devices/" + device.id() + "/data-sources/" + dataSource.id() + "/token",
            HttpMethod.POST,
            new HttpEntity<>(headersFor(userId, "datasource-token@example.com")),
            SourceTokenResponse.class
        );
        assertThat(tokenResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(tokenResponse.getBody()).isNotNull();

        ResponseEntity<String> unauthorized = restTemplate.getForEntity(
            "/internal/devices/{deviceId}/data-sources/{sourceId}/exists",
            String.class,
            device.id(),
            "plug-secure-001"
        );
        assertThat(unauthorized.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        ResponseEntity<String> exists = restTemplate.exchange(
            "/internal/devices/" + device.id() + "/data-sources/plug-secure-001/exists",
            HttpMethod.GET,
            new HttpEntity<>(internalHeaders()),
            String.class
        );
        assertThat(exists.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(exists.getBody()).contains("\"exists\":true");

        ResponseEntity<String> byTokenPrefix = restTemplate.exchange(
            "/internal/data-sources/by-token-prefix/" + tokenResponse.getBody().tokenPrefix(),
            HttpMethod.GET,
            new HttpEntity<>(internalHeaders()),
            String.class
        );
        assertThat(byTokenPrefix.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(byTokenPrefix.getBody()).contains("\"tokenHash\"");
        assertThat(byTokenPrefix.getBody()).doesNotContain(tokenResponse.getBody().token());
    }

    @Test
    void internalOwnershipCheckReturnsAccessDecision() {
        UUID ownerId = UUID.randomUUID();
        UUID foreignId = UUID.randomUUID();
        LocationResponse location = createLocation(ownerId, "Owner kitchen");
        DeviceResponse device = createDevice(ownerId, location.id(), "Owner fridge");

        ResponseEntity<String> ownerAccess = restTemplate.exchange(
            "/internal/devices/" + device.id() + "/access?userId=" + ownerId,
            HttpMethod.GET,
            new HttpEntity<>(internalHeaders()),
            String.class
        );
        ResponseEntity<String> foreignAccess = restTemplate.exchange(
            "/internal/devices/" + device.id() + "/access?userId=" + foreignId,
            HttpMethod.GET,
            new HttpEntity<>(internalHeaders()),
            String.class
        );

        assertThat(ownerAccess.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ownerAccess.getBody()).contains("\"allowed\":true");
        assertThat(foreignAccess.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(foreignAccess.getBody()).contains("\"allowed\":false");
    }

    @Test
    void internalOwnerLookupReturnsDeviceAccountId() {
        UUID ownerId = UUID.randomUUID();
        LocationResponse location = createLocation(ownerId, "Lookup kitchen");
        DeviceResponse device = createDevice(ownerId, location.id(), "Lookup fridge");

        ResponseEntity<String> ownerLookup = restTemplate.exchange(
            "/internal/devices/" + device.id() + "/owner",
            HttpMethod.GET,
            new HttpEntity<>(internalHeaders()),
            String.class
        );

        assertThat(ownerLookup.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ownerLookup.getBody()).contains("\"deviceId\":\"" + device.id());
        assertThat(ownerLookup.getBody()).contains(
            "\"accountId\":\"" + deviceRepository.findById(device.id()).orElseThrow().getAccountId()
        );
    }

    @Test
    void readsAndUpdatesAnalyticsConfigForOwnedDevice() {
        UUID userId = UUID.randomUUID();
        LocationResponse location = createLocation(userId, "Analytics kitchen");
        DeviceResponse device = createDevice(userId, location.id(), "Analytics fridge");

        ResponseEntity<DeviceAnalyticsConfigResponse> defaultResponse = restTemplate.exchange(
            "/devices/" + device.id() + "/analytics-config",
            HttpMethod.GET,
            new HttpEntity<>(headersFor(userId, "analytics@example.com")),
            DeviceAnalyticsConfigResponse.class
        );
        ResponseEntity<String> updateResponse = restTemplate.exchange(
            "/devices/" + device.id() + "/analytics-config",
            HttpMethod.PATCH,
            new HttpEntity<>(
                Map.of("enabled", false, "config", Map.of("baselineWindowDays", 14)),
                headersFor(userId, "analytics@example.com")
            ),
            String.class
        );

        assertThat(defaultResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(defaultResponse.getBody()).isNotNull();
        assertThat(defaultResponse.getBody().enabled()).isTrue();
        assertThat(updateResponse.getStatusCode())
            .as(updateResponse.getBody())
            .isEqualTo(HttpStatus.OK);
        assertThat(updateResponse.getBody()).contains("\"enabled\":false");
        assertThat(updateResponse.getBody()).contains("baselineWindowDays");
    }

    @Test
    void managesSensorsForOwnedDeviceOnly() {
        UUID ownerId = UUID.randomUUID();
        UUID foreignId = UUID.randomUUID();
        LocationResponse location = createLocation(ownerId, "Sensor kitchen");
        DeviceResponse device = createDevice(ownerId, location.id(), "Sensor fridge");

        ResponseEntity<SensorResponse> createResponse = restTemplate.exchange(
            "/devices/" + device.id() + "/sensors",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of(
                    "name",
                    "Compressor temperature",
                    "type",
                    "TEMPERATURE",
                    "unit",
                    "C",
                    "metricMapping",
                    "temperature",
                    "metadata",
                    Map.of("placement", "compressor")
                ),
                headersFor(ownerId, "sensor-owner@example.com")
            ),
            SensorResponse.class
        );
        SensorResponse created = createResponse.getBody();
        ResponseEntity<SensorResponse[]> listResponse = restTemplate.exchange(
            "/devices/" + device.id() + "/sensors",
            HttpMethod.GET,
            new HttpEntity<>(headersFor(ownerId, "sensor-owner@example.com")),
            SensorResponse[].class
        );
        ResponseEntity<SensorResponse> updateResponse = restTemplate.exchange(
            "/devices/" + device.id() + "/sensors/" + created.id(),
            HttpMethod.PATCH,
            new HttpEntity<>(
                Map.of(
                    "name",
                    "Door switch",
                    "type",
                    "CONTACT",
                    "unit",
                    "state",
                    "metricMapping",
                    "door_open",
                    "metadata",
                    Map.of("normallyOpen", true)
                ),
                headersFor(ownerId, "sensor-owner@example.com")
            ),
            SensorResponse.class
        );
        ResponseEntity<String> foreignGet = restTemplate.exchange(
            "/devices/" + device.id() + "/sensors/" + created.id(),
            HttpMethod.GET,
            new HttpEntity<>(headersFor(foreignId, "sensor-foreign@example.com")),
            String.class
        );
        ResponseEntity<Void> deleteResponse = restTemplate.exchange(
            "/devices/" + device.id() + "/sensors/" + created.id(),
            HttpMethod.DELETE,
            new HttpEntity<>(headersFor(ownerId, "sensor-owner@example.com")),
            Void.class
        );
        ResponseEntity<String> getAfterDelete = restTemplate.exchange(
            "/devices/" + device.id() + "/sensors/" + created.id(),
            HttpMethod.GET,
            new HttpEntity<>(headersFor(ownerId, "sensor-owner@example.com")),
            String.class
        );

        assertThat(createResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(created).isNotNull();
        assertThat(created.metricMapping()).isEqualTo("temperature");
        assertThat(created.metadata()).containsEntry("placement", "compressor");
        assertThat(listResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listResponse.getBody()).extracting(SensorResponse::id).contains(created.id());
        assertThat(updateResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(updateResponse.getBody().name()).isEqualTo("Door switch");
        assertThat(updateResponse.getBody().metricMapping()).isEqualTo("door_open");
        assertThat(foreignGet.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(deleteResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(getAfterDelete.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    private LocationResponse createLocation(UUID userId, String name) {
        ResponseEntity<LocationResponse> response = restTemplate.exchange(
            "/locations",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of("name", name, "description", "Test location"),
                headersFor(userId, "user@example.com")
            ),
            LocationResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }

    private DeviceResponse createDevice(UUID userId, UUID locationId, String name) {
        ResponseEntity<String> response = restTemplate.exchange(
            "/devices",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of(
                    "locationId",
                    locationId.toString(),
                    "name",
                    name,
                    "type",
                    "FRIDGE",
                    "manufacturer",
                    "Bosch",
                    "model",
                    "Unknown"
                ),
                headersFor(userId, "user@example.com")
            ),
            String.class
        );

        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
        try {
            return objectMapper.readValue(response.getBody(), DeviceResponse.class);
        } catch (Exception exception) {
            throw new IllegalStateException("Failed to parse device response", exception);
        }
    }

    private DataSourceResponse createDataSource(UUID userId, UUID deviceId, String sourceId) {
        ResponseEntity<DataSourceResponse> response = restTemplate.exchange(
            "/devices/" + deviceId + "/data-sources",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of("sourceType", "SMART_PLUG", "protocol", "REST", "externalId", sourceId),
                headersFor(userId, "datasource@example.com")
            ),
            DataSourceResponse.class
        );
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }

    private HttpHeaders headersFor(UUID userId, String email) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(SignedUserTokens.create(userId, email, "USER"));
        headers.set("X-User-Email", email);
        headers.set("X-User-Role", "USER");
        return headers;
    }

    private HttpHeaders textHeadersFor(UUID userId, String email) {
        HttpHeaders headers = headersFor(userId, email);
        headers.setContentType(MediaType.TEXT_PLAIN);
        return headers;
    }

    private HttpHeaders internalHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Internal-Service-Token", IsolatedTestEnvironment.INTERNAL_TOKEN);
        return headers;
    }
}
