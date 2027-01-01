package com.voltcanary.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.voltcanary.common.security.JwtAccessTokenService;
import com.voltcanary.common.security.UserRole;
import com.voltcanary.common.web.InternalServiceToken;
import com.voltcanary.dashboard.adapter.HttpDashboardOwnership;
import com.voltcanary.dashboard.config.DashboardHttpProperties;
import com.voltcanary.dashboard.config.DashboardReadProperties;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.port.DashboardEvidenceReads;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class HttpDashboardOwnershipTest {

    private static final String TOKEN = "internal token of this test";

    private final UUID user = UUID.randomUUID();
    private final UUID account = UUID.randomUUID();
    private final AtomicInteger status = new AtomicInteger(200);
    private final AtomicInteger identityReads = new AtomicInteger();
    private final AtomicInteger accountBootstrapReads = new AtomicInteger();
    private volatile String userStatus = "ACTIVE";
    private volatile String accountStatus = "ACTIVE";
    private volatile UUID accountUser;
    private final AtomicInteger resourceReads = new AtomicInteger();
    private volatile UnaryOperator<JsonNode> readable = UnaryOperator.identity();
    private HttpServer server;
    private HttpDashboardOwnership ownership;
    private String authorization;

    @BeforeEach
    void start() throws Exception {
        accountUser = user;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String body;
            if (path.equals("/auth/me")) {
                identityReads.incrementAndGet();
                body =
                    "{\"id\":\"" +
                    user +
                    "\",\"role\":\"ADMIN\",\"status\":\"" +
                    userStatus +
                    "\"}";
            } else if (path.equals("/accounts/current")) {
                accountBootstrapReads.incrementAndGet();
                body =
                    "{\"id\":\"" +
                    account +
                    "\",\"userId\":\"" +
                    accountUser +
                    "\",\"status\":\"" +
                    accountStatus +
                    "\"}";
            } else if (path.equals("/internal/dashboard/readable-resources")) {
                resourceReads.incrementAndGet();
                assertThat(
                    exchange.getRequestHeaders().getFirst(InternalServiceToken.HEADER)
                ).isEqualTo(TOKEN);
                var asked = new ObjectMapper().readTree(exchange.getRequestBody());
                body = readable.apply(asked).toString();
            } else {
                body = "{}";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status.get(), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        ownership = new HttpDashboardOwnership(
            new DashboardHttpProperties(base, base, Duration.ofSeconds(1)),
            new DashboardReadProperties(base, base, base, base, TOKEN, Duration.ofSeconds(1)),
            new JwtAccessTokenService("dev-rsa", "", "voltcanary-identity", "voltcanary-api"),
            new ObjectMapper(),
            mock(DashboardEvidenceReads.class)
        );
        authorization =
            "Bearer " +
            new JwtAccessTokenService("test", "voltcanary-identity", "voltcanary-api").create(
                user.toString(),
                "fixture@example.invalid",
                UserRole.ADMIN,
                60
            );
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void resolvesSignedActorAndRechecksCurrentLifecycleEveryTime() {
        assertThat(ownership.resolve(authorization).accountId()).isEqualTo(account);
        assertThat(ownership.resolve(authorization).userId()).isEqualTo(user);
        userStatus = "DISABLED";
        assertFailure(DashboardFailureCode.ACTOR_INACTIVE, () -> ownership.resolve(authorization));
        assertThat(identityReads.get()).isEqualTo(3);
    }

    @Test
    void inactiveOrMismatchedAccountNeverGrantsOwnership() {
        accountStatus = "DELETED";
        assertFailure(DashboardFailureCode.ACTOR_INACTIVE, () -> ownership.resolve(authorization));
        accountStatus = "ACTIVE";
        accountUser = UUID.randomUUID();
        assertFailure(DashboardFailureCode.ACTOR_INACTIVE, () -> ownership.resolve(authorization));
    }

    @Test
    void unavailableDependencyDoesNotServeCachedAuthorization() {
        ownership.resolve(authorization);
        status.set(503);
        assertFailure(DashboardFailureCode.OWNERSHIP_UNAVAILABLE, () ->
            ownership.resolve(authorization)
        );
        status.set(401);
        assertFailure(DashboardFailureCode.UNAUTHENTICATED, () -> ownership.resolve(authorization));
    }

    @Test
    void invalidTokensFailBeforeConsultingOwnershipServices() {
        assertFailure(DashboardFailureCode.UNAUTHENTICATED, () ->
            ownership.resolve("Bearer malformed")
        );
        assertFailure(DashboardFailureCode.UNAUTHENTICATED, () -> ownership.resolve(null));
        assertThat(identityReads.get()).isZero();
    }

    @Test
    void queryActorUsesReadOnlyActiveScopeAndNeverBootstrapsAccounts() {
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        var reads = org.mockito.Mockito.mock(
            com.voltcanary.dashboard.port.DashboardEvidenceReads.class
        );
        org.mockito.Mockito.when(reads.activeActor(authorization, user)).thenReturn(
            new com.voltcanary.dashboard.domain.DashboardActor(user, account)
        );
        var readOnly = new HttpDashboardOwnership(
            new DashboardHttpProperties(base, base, Duration.ofSeconds(1)),
            new DashboardReadProperties(base, base, base, base, TOKEN, Duration.ofSeconds(1)),
            new JwtAccessTokenService("dev-rsa", "", "voltcanary-identity", "voltcanary-api"),
            new ObjectMapper(),
            reads
        );
        assertThat(readOnly.resolveReadOnly(authorization).accountId()).isEqualTo(account);
        assertThat(accountBootstrapReads.get()).isZero();
        userStatus = "DISABLED";
        assertFailure(DashboardFailureCode.ACTOR_INACTIVE, () ->
            readOnly.resolveReadOnly(authorization)
        );
        org.mockito.Mockito.verify(reads, org.mockito.Mockito.times(1)).activeActor(
            authorization,
            user
        );
    }

    @ParameterizedTest
    @ValueSource(ints = { 1, 500 })
    void asksForAnyNumberOfResourcesWithOneRequest(int count) {
        var ids = Stream.generate(UUID::randomUUID).limit(count).collect(Collectors.toSet());

        assertThat(ownership.readableDevices(authorization, ids, null)).isEqualTo(ids);
        assertThat(resourceReads.get()).isEqualTo(1);
        assertThat(ownership.readableLocations(authorization, ids, null)).isEqualTo(ids);
        assertThat(resourceReads.get()).isEqualTo(2);
        assertThat(ownership.readableDevices(authorization, Set.of(), null)).isEmpty();
        assertThat(resourceReads.get()).isEqualTo(2);
    }

    @Test
    void anInactiveAccountReadsNothingAndAFailedReadIsNotADenial() {
        var ids = Set.of(UUID.randomUUID());
        status.set(403);
        assertThat(ownership.readableDevices(authorization, ids, null)).isEmpty();
        status.set(503);
        assertFailure(DashboardFailureCode.OWNERSHIP_UNAVAILABLE, () ->
            ownership.readableDevices(authorization, ids, null)
        );
    }

    @Test
    void resourcesThatWereNotAskedForAreIgnored() {
        readable = asked ->
            new ObjectMapper().valueToTree(Map.of("deviceIds", List.of(UUID.randomUUID())));
        assertThat(
            ownership.readableDevices(authorization, Set.of(UUID.randomUUID()), null)
        ).isEmpty();
    }

    private void assertFailure(DashboardFailureCode code, Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(DashboardFailure.class, failure ->
            assertThat(failure.code()).isEqualTo(code)
        );
    }
}
