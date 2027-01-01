package com.voltcanary.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.voltcanary.common.events.identity.UserStatus;
import com.voltcanary.common.security.JwtAccessTokenService;
import com.voltcanary.common.security.UserRole;
import com.voltcanary.identity.domain.User;
import com.voltcanary.identity.dto.AdminUserResponse;
import com.voltcanary.identity.dto.AuthTokenResponse;
import com.voltcanary.identity.dto.MeResponse;
import com.voltcanary.identity.dto.RegisterResponse;
import com.voltcanary.identity.repository.LoginAuditRepository;
import com.voltcanary.identity.repository.RefreshTokenRepository;
import com.voltcanary.identity.repository.UserRepository;
import com.voltcanary.identity.security.RefreshTokenService;
import com.voltcanary.identity.service.DeviceAccountLifecycleClient;
import com.voltcanary.identity.service.IdentityLifecycleOutboxService;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@AutoConfigureTestRestTemplate
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "spring.datasource.url=jdbc:h2:mem:auth-registration-test;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.open-in-view=false",
        "app.auth.login.max-attempts-per-email=100",
        "app.auth.login.max-attempts-per-ip=1000",
    }
)
class AuthRegistrationTest {

    @Autowired
    private com.voltcanary.identity.service.RecoveryTokenCleanup recoveryTokenCleanup;

    @Test
    void recoveryCleanupRemovesExpiredTokensAndKeepsUnexpiredTokens() {
        var user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail("cleanup-" + UUID.randomUUID() + "@example.test");
        user.setPasswordHash("unused");
        user.setRole(UserRole.USER);
        user.setStatus(UserStatus.ACTIVE);
        user.setCreatedAt(Instant.now());
        user.setUpdatedAt(Instant.now());
        userRepository.save(user);
        var now = Instant.now();
        for (String table : java.util.List.of(
            "password_reset_tokens",
            "email_verification_tokens"
        )) {
            for (int index = 0; index < 3; index++) {
                jdbc.update(
                    "insert into " +
                        table +
                        "(id,user_id,token_hash,created_at,expires_at,used_at) values(?,?,?,?,?,?)",
                    UUID.randomUUID(),
                    user.getId(),
                    UUID.randomUUID().toString(),
                    java.sql.Timestamp.from(now.minusSeconds(120)),
                    java.sql.Timestamp.from(
                        index < 2 ? now.minusSeconds(60) : now.plusSeconds(600)
                    ),
                    index == 0 ? null : java.sql.Timestamp.from(now.minusSeconds(90))
                );
            }
        }
        recoveryTokenCleanup.deleteExpired();
        for (String table : java.util.List.of(
            "password_reset_tokens",
            "email_verification_tokens"
        )) {
            assertThat(
                jdbc.queryForObject(
                    "select count(*) from " + table + " where user_id=?",
                    Integer.class,
                    user.getId()
                )
            ).isEqualTo(1);
            assertThat(
                jdbc
                    .queryForObject(
                        "select expires_at from " + table + " where user_id=?",
                        java.sql.Timestamp.class,
                        user.getId()
                    )
                    .toInstant()
            ).isAfter(now);
        }
    }

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private com.voltcanary.identity.service.RecoveryMail recoveryMail;

    private String deliveredCode(String email, String purpose) {
        var code = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(recoveryMail).queue(
            org.mockito.ArgumentMatchers.eq(email),
            org.mockito.ArgumentMatchers.eq(purpose),
            code.capture()
        );
        return code.getValue();
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @MockitoSpyBean
    private IdentityLifecycleOutboxService lifecycleOutbox;

    @Autowired
    private JdbcTemplate jdbc;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private DeviceAccountLifecycleClient deviceLifecycle;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private LoginAuditRepository loginAuditRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private void assertLifecycleOutbox(UUID userId, String status) {
        var payloads = jdbc.queryForList(
            "select payload_json from identity_event_outbox where message_key=?",
            String.class,
            userId.toString()
        );
        assertThat(payloads).anySatisfy(payload ->
            assertThat(payload).contains("\"status\":\"" + status + "\"")
        );
        org.mockito.Mockito.verifyNoInteractions(deviceLifecycle);
    }

    @Test
    void staleAdminTokenCannotAuthorizeAfterRoleOrStatusRevocation() {
        String email = "authority-" + UUID.randomUUID() + "@example.test";
        register(email, "Password123!");
        User admin = userRepository.findByEmail(email).orElseThrow();
        admin.setRole(UserRole.ADMIN);
        userRepository.saveAndFlush(admin);
        var tokens = login(email, "Password123!").getBody();
        var headers = new HttpHeaders();
        headers.setBearerAuth(tokens.accessToken());
        admin = userRepository.findByEmail(email).orElseThrow();
        admin.setRole(UserRole.USER);
        userRepository.saveAndFlush(admin);
        assertThat(
            restTemplate
                .exchange(
                    "/auth/admin/users",
                    HttpMethod.GET,
                    new HttpEntity<>(headers),
                    String.class
                )
                .getStatusCode()
        ).isEqualTo(HttpStatus.FORBIDDEN);
        admin = userRepository.findByEmail(email).orElseThrow();
        admin.setRole(UserRole.ADMIN);
        admin.setStatus(UserStatus.DISABLED);
        userRepository.saveAndFlush(admin);
        assertThat(
            restTemplate
                .exchange(
                    "/auth/admin/users",
                    HttpMethod.GET,
                    new HttpEntity<>(headers),
                    String.class
                )
                .getStatusCode()
        ).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void staleUserWriteCannotUndoAnAccountBlock() {
        String email = "version-" + UUID.randomUUID() + "@example.test";
        UUID id = register(email, "Password123!").userId();
        User passwordChange = userRepository.findById(id).orElseThrow();
        User block = userRepository.findById(id).orElseThrow();
        block.setStatus(UserStatus.DISABLED);
        userRepository.saveAndFlush(block);
        passwordChange.setPasswordHash("stale-password-hash");
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
            userRepository.saveAndFlush(passwordChange)
        ).isInstanceOf(org.springframework.dao.OptimisticLockingFailureException.class);
        assertThat(userRepository.findById(id).orElseThrow().getStatus()).isEqualTo(
            UserStatus.DISABLED
        );
    }

    @Test
    void adminPaginationUsesLiteralSearchAndRejectsInvalidBounds() {
        String prefix = "paging-" + UUID.randomUUID();
        register(prefix + "-admin@example.test", "Password123!");
        User admin = userRepository.findByEmail(prefix + "-admin@example.test").orElseThrow();
        admin.setRole(UserRole.ADMIN);
        userRepository.saveAndFlush(admin);
        register(prefix + "-a_b@example.test", "Password123!");
        register(prefix + "-acb@example.test", "Password123!");
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(
            login(prefix + "-admin@example.test", "Password123!")
                .getBody()
                .accessToken()
        );
        var literal = restTemplate.exchange(
            "/auth/admin/users?search={search}&size=1",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            AdminUserResponse[].class,
            prefix + "-a_b"
        );
        assertThat(literal.getBody())
            .extracting(AdminUserResponse::email)
            .containsExactly(prefix + "-a_b@example.test");
        var first = restTemplate.exchange(
            "/auth/admin/users?search={search}&size=1&page=0",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            AdminUserResponse[].class,
            prefix
        );
        var second = restTemplate.exchange(
            "/auth/admin/users?search={search}&size=1&page=1",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            AdminUserResponse[].class,
            prefix
        );
        assertThat(first.getBody()).hasSize(1);
        assertThat(second.getBody()).hasSize(1);
        assertThat(first.getBody()[0].id()).isNotEqualTo(second.getBody()[0].id());
        assertThat(
            restTemplate
                .exchange(
                    "/auth/admin/users?page=-1",
                    HttpMethod.GET,
                    new HttpEntity<>(headers),
                    String.class
                )
                .getStatusCode()
        ).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(
            restTemplate
                .exchange(
                    "/auth/admin/users?size=201",
                    HttpMethod.GET,
                    new HttpEntity<>(headers),
                    String.class
                )
                .getStatusCode()
        ).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void simultaneousRegistrationsReturnOneSuccessAndOneConflict() throws Exception {
        String email = "registration-race-" + UUID.randomUUID() + "@example.test";
        var barrier = new java.util.concurrent.CyclicBarrier(2);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<HttpStatus> registration = () -> {
                barrier.await(5, java.util.concurrent.TimeUnit.SECONDS);
                return HttpStatus.valueOf(
                    restTemplate
                        .postForEntity(
                            "/auth/register",
                            Map.of("email", email, "password", "Password123!"),
                            String.class
                        )
                        .getStatusCode()
                        .value()
                );
            };
            var first = executor.submit(registration);
            var second = executor.submit(registration);
            assertThat(
                java.util.List.of(
                    first.get(15, java.util.concurrent.TimeUnit.SECONDS),
                    second.get(15, java.util.concurrent.TimeUnit.SECONDS)
                )
            ).containsExactlyInAnyOrder(HttpStatus.OK, HttpStatus.CONFLICT);
        }
    }

    @Test
    void registerCreatesUserWithHashedPassword() {
        ResponseEntity<RegisterResponse> response = restTemplate.postForEntity(
            "/auth/register",
            Map.of("email", "User@example.com", "password", "Password123!"),
            RegisterResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().email()).isEqualTo("user@example.com");
        assertThat(response.getBody().userId()).isNotNull();

        User saved = userRepository.findByEmail("user@example.com").orElseThrow();
        assertThat(saved.getId()).isEqualTo(response.getBody().userId());
        assertThat(saved.getRole()).isEqualTo(UserRole.USER);
        assertThat(saved.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(saved.isEmailVerified()).isFalse();
        assertThat(saved.getPasswordHash()).isNotEqualTo("Password123!");
        assertThat(passwordEncoder.matches("Password123!", saved.getPasswordHash())).isTrue();
    }

    @Test
    void registerRejectsDuplicateEmail() {
        Map<String, String> request = Map.of(
            "email",
            "duplicate@example.com",
            "password",
            "Password123!"
        );

        ResponseEntity<RegisterResponse> first = restTemplate.postForEntity(
            "/auth/register",
            request,
            RegisterResponse.class
        );
        ResponseEntity<String> second = restTemplate.postForEntity(
            "/auth/register",
            request,
            String.class
        );

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(second.getBody()).contains("duplicate_email");
    }

    @Test
    void registerRejectsWeakPassword() {
        ResponseEntity<String> response = restTemplate.postForEntity(
            "/auth/register",
            Map.of("email", "weak@example.com", "password", "password"),
            String.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("validation_failed");
    }

    @Test
    void loginReturnsTokens() {
        register("login@example.com", "Password123!");

        ResponseEntity<AuthTokenResponse> response = login("login@example.com", "Password123!");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().accessToken()).isNotBlank();
        assertThat(response.getBody().refreshToken()).isNotBlank();
        assertThat(response.getBody().tokenType()).isEqualTo("Bearer");
        assertThat(response.getBody().expiresIn()).isEqualTo(900);
        assertAccessTokenClaims(response.getBody().accessToken());
    }

    @Test
    void loginRejectsWrongPassword() {
        register("wrong-password@example.com", "Password123!");
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Forwarded-For", "203.0.113.10");
        headers.set("User-Agent", "VoltCanary-Test/1.0");
        headers.set("X-Correlation-Id", "audit-correlation-id");

        ResponseEntity<String> response = restTemplate.postForEntity(
            "/auth/login",
            new HttpEntity<>(
                Map.of("email", "wrong-password@example.com", "password", "Wrong123!"),
                headers
            ),
            String.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).contains("authentication_failed");
        assertThat(loginAuditRepository.findAll()).anySatisfy(audit -> {
            assertThat(audit.getEmail()).isEqualTo("wrong-password@example.com");
            assertThat(audit.isSuccessful()).isFalse();
            assertThat(audit.getFailureReason()).isEqualTo("wrong_password");
            assertThat(audit.getFailureCategory()).isEqualTo("wrong_password");
            assertThat(audit.getIpAddress()).isEqualTo("203.0.113.10");
            assertThat(audit.getUserAgent()).isEqualTo("VoltCanary-Test/1.0");
            assertThat(audit.getCorrelationId()).isEqualTo("audit-correlation-id");
        });
    }

    @Test
    void loginTemporarilyLocksEmailAfterRepeatedFailures() {
        register("locked-login@example.com", "Password123!");

        for (int attempt = 0; attempt < 5; attempt++) {
            ResponseEntity<String> response = restTemplate.postForEntity(
                "/auth/login",
                Map.of("email", "locked-login@example.com", "password", "Wrong123!"),
                String.class
            );

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(response.getBody()).contains("authentication_failed");
        }

        ResponseEntity<String> lockedResponse = restTemplate.postForEntity(
            "/auth/login",
            Map.of("email", "locked-login@example.com", "password", "Password123!"),
            String.class
        );

        assertThat(lockedResponse.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(lockedResponse.getBody()).contains("authentication_failed");
        assertThat(lockedResponse.getBody()).doesNotContain("locked");
    }

    @Test
    void loginRejectsDisabledUser() {
        register("disabled-login@example.com", "Password123!");
        User user = userRepository.findByEmail("disabled-login@example.com").orElseThrow();
        user.setStatus(UserStatus.DISABLED);
        userRepository.save(user);

        ResponseEntity<String> response = restTemplate.postForEntity(
            "/auth/login",
            Map.of("email", "disabled-login@example.com", "password", "Password123!"),
            String.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).contains("authentication_failed");
    }

    @Test
    void meReturnsCurrentUserWithValidToken() {
        register("me@example.com", "Password123!");
        AuthTokenResponse tokens = login("me@example.com", "Password123!").getBody();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(tokens.accessToken());
        ResponseEntity<MeResponse> response = restTemplate.exchange(
            "/auth/me",
            org.springframework.http.HttpMethod.GET,
            new HttpEntity<>(headers),
            MeResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().email()).isEqualTo("me@example.com");
        assertThat(response.getBody().role()).isEqualTo(UserRole.USER);
        assertThat(response.getBody().status()).isEqualTo(UserStatus.ACTIVE);
        assertThat(response.getBody().emailVerified()).isFalse();
        assertThat(response.getBody().id()).isNotNull();
    }

    @Test
    void adminCanListUsersChangeRoleAndRevokeUserSessions() {
        register("admin@example.com", "Password123!");
        register("managed@example.com", "Password123!");
        User admin = userRepository.findByEmail("admin@example.com").orElseThrow();
        admin.setRole(UserRole.ADMIN);
        userRepository.save(admin);
        User managed = userRepository.findByEmail("managed@example.com").orElseThrow();
        AuthTokenResponse adminTokens = login("admin@example.com", "Password123!").getBody();
        AuthTokenResponse managedTokens = login("managed@example.com", "Password123!").getBody();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(adminTokens.accessToken());
        ResponseEntity<String> listedUsers = restTemplate.exchange(
            "/auth/admin/users",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            String.class
        );
        ResponseEntity<String> roleUpdate = restTemplate.exchange(
            "/auth/admin/users/" + managed.getId() + "/role",
            HttpMethod.PATCH,
            new HttpEntity<>(Map.of("role", "SUPPORT"), headers),
            String.class
        );
        assertThat(
            restTemplate
                .postForEntity(
                    "/auth/refresh",
                    Map.of("refreshToken", managedTokens.refreshToken()),
                    String.class
                )
                .getStatusCode()
        ).isEqualTo(HttpStatus.UNAUTHORIZED);
        managedTokens = login("managed@example.com", "Password123!").getBody();
        ResponseEntity<String> sessions = restTemplate.exchange(
            "/auth/admin/users/" + managed.getId() + "/sessions",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            String.class
        );
        ResponseEntity<String> revoke = restTemplate.exchange(
            "/auth/admin/users/" + managed.getId() + "/sessions/revoke",
            HttpMethod.POST,
            new HttpEntity<>(headers),
            String.class
        );
        ResponseEntity<String> refreshAfterRevoke = restTemplate.postForEntity(
            "/auth/refresh",
            Map.of("refreshToken", managedTokens.refreshToken()),
            String.class
        );

        assertThat(listedUsers.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listedUsers.getBody()).contains("admin@example.com", "managed@example.com");
        assertThat(roleUpdate.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(userRepository.findById(managed.getId()).orElseThrow().getRole()).isEqualTo(
            UserRole.SUPPORT
        );
        assertThat(sessions.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(sessions.getBody()).contains(managed.getId().toString(), "\"active\":true");
        assertThat(revoke.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(revoke.getBody()).contains("revokedCount");
        assertThat(refreshAfterRevoke.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void adminRoleUpdatesRejectUnknownNamesAndNonTextualValuesWithoutChangingTheUser() {
        register("role-contract-admin@example.invalid", "Password123!");
        register("role-contract-managed@example.invalid", "Password123!");
        User admin = userRepository
            .findByEmail("role-contract-admin@example.invalid")
            .orElseThrow();
        admin.setRole(UserRole.ADMIN);
        userRepository.save(admin);
        User managed = userRepository
            .findByEmail("role-contract-managed@example.invalid")
            .orElseThrow();
        var tokens = login("role-contract-admin@example.invalid", "Password123!").getBody();
        var headers = new HttpHeaders();
        headers.setBearerAuth(tokens.accessToken());
        for (Object role : java.util.List.of(
            0,
            1,
            true,
            1.5,
            "0",
            "VIEWER",
            "OWNER",
            "VCL_WORKER",
            "UNKNOWN"
        )) {
            var response = restTemplate.exchange(
                "/auth/admin/users/" + managed.getId() + "/role",
                HttpMethod.PATCH,
                new HttpEntity<>(Map.of("role", role), headers),
                String.class
            );
            assertThat(response.getStatusCode())
                .as("Role input %s", role)
                .isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(userRepository.findById(managed.getId()).orElseThrow().getRole()).isEqualTo(
                UserRole.USER
            );
        }
    }

    @Test
    void adminCanSoftDeleteUserAndSessionsAreRevoked() {
        register("delete-admin@example.com", "Password123!");
        register("delete-managed@example.com", "Password123!");
        User admin = userRepository.findByEmail("delete-admin@example.com").orElseThrow();
        admin.setRole(UserRole.ADMIN);
        userRepository.save(admin);
        User managed = userRepository.findByEmail("delete-managed@example.com").orElseThrow();
        AuthTokenResponse adminTokens = login("delete-admin@example.com", "Password123!").getBody();
        AuthTokenResponse managedTokens = login(
            "delete-managed@example.com",
            "Password123!"
        ).getBody();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(adminTokens.accessToken());
        ResponseEntity<String> deleted = restTemplate.exchange(
            "/auth/admin/users/" + managed.getId(),
            HttpMethod.DELETE,
            new HttpEntity<>(headers),
            String.class
        );
        ResponseEntity<String> loginAfterDelete = restTemplate.postForEntity(
            "/auth/login",
            Map.of("email", "delete-managed@example.com", "password", "Password123!"),
            String.class
        );
        ResponseEntity<String> refreshAfterDelete = restTemplate.postForEntity(
            "/auth/refresh",
            Map.of("refreshToken", managedTokens.refreshToken()),
            String.class
        );

        assertLifecycleOutbox(managed.getId(), "DELETED");
        assertThat(deleted.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(deleted.getBody()).contains("\"status\":\"DELETED\"");
        assertThat(userRepository.findById(managed.getId()).orElseThrow().getStatus()).isEqualTo(
            UserStatus.DELETED
        );
        assertThat(loginAfterDelete.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(refreshAfterDelete.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(refreshTokenRepository.findByUserId(managed.getId())).allSatisfy(token ->
            assertThat(token.getRevokedAt()).isNotNull()
        );
    }

    @Test
    void adminStatusChangeRevokesSessionsWhenUserBecomesInactive() {
        register("status-admin@example.com", "Password123!");
        register("status-managed@example.com", "Password123!");
        User admin = userRepository.findByEmail("status-admin@example.com").orElseThrow();
        admin.setRole(UserRole.ADMIN);
        userRepository.save(admin);
        User managed = userRepository.findByEmail("status-managed@example.com").orElseThrow();
        AuthTokenResponse adminTokens = login("status-admin@example.com", "Password123!").getBody();
        AuthTokenResponse managedTokens = login(
            "status-managed@example.com",
            "Password123!"
        ).getBody();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(adminTokens.accessToken());
        ResponseEntity<String> disabled = restTemplate.exchange(
            "/auth/admin/users/" + managed.getId() + "/status",
            HttpMethod.PATCH,
            new HttpEntity<>(Map.of("status", "DISABLED"), headers),
            String.class
        );
        ResponseEntity<String> refreshAfterDisable = restTemplate.postForEntity(
            "/auth/refresh",
            Map.of("refreshToken", managedTokens.refreshToken()),
            String.class
        );

        assertLifecycleOutbox(managed.getId(), "DISABLED");
        assertThat(disabled.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(disabled.getBody()).contains("\"status\":\"DISABLED\"");
        assertThat(refreshAfterDisable.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void failedOutboxWriteRollsBackStatusChangeAndSessionRevocation() {
        register("rollback-admin@example.com", "Password123!");
        register("rollback-managed@example.com", "Password123!");
        User admin = userRepository.findByEmail("rollback-admin@example.com").orElseThrow();
        admin.setRole(UserRole.ADMIN);
        userRepository.save(admin);
        User managed = userRepository.findByEmail("rollback-managed@example.com").orElseThrow();
        var adminTokens = login(admin.getEmail(), "Password123!").getBody();
        var managedTokens = login(managed.getEmail(), "Password123!").getBody();
        org.mockito.Mockito.doThrow(new IllegalStateException("outbox unavailable"))
            .when(lifecycleOutbox)
            .enqueueAccountLifecycle(org.mockito.ArgumentMatchers.any());
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(adminTokens.accessToken());
        var response = restTemplate.exchange(
            "/auth/admin/users/" + managed.getId() + "/status",
            HttpMethod.PATCH,
            new HttpEntity<>(Map.of("status", "DISABLED"), headers),
            String.class
        );
        assertThat(response.getStatusCode().is5xxServerError()).isTrue();
        assertThat(userRepository.findById(managed.getId()).orElseThrow().getStatus()).isEqualTo(
            UserStatus.ACTIVE
        );
        assertThat(refreshTokenRepository.findByUserId(managed.getId())).anySatisfy(token ->
            assertThat(token.getRevokedAt()).isNull()
        );
        assertThat(
            restTemplate
                .postForEntity(
                    "/auth/refresh",
                    Map.of("refreshToken", managedTokens.refreshToken()),
                    String.class
                )
                .getStatusCode()
        ).isEqualTo(HttpStatus.OK);
        org.mockito.Mockito.verifyNoInteractions(deviceLifecycle);
    }

    @Test
    void adminEndpointsRejectRegularUsers() {
        register("regular-admin-check@example.com", "Password123!");
        AuthTokenResponse tokens = login(
            "regular-admin-check@example.com",
            "Password123!"
        ).getBody();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(tokens.accessToken());
        ResponseEntity<String> response = restTemplate.exchange(
            "/auth/admin/users",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            String.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).contains("authorization_failed");
    }

    @Test
    void meRejectsInvalidAccessToken() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth("not-a-jwt");

        ResponseEntity<String> response = restTemplate.exchange(
            "/auth/me",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            String.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).contains("authentication_failed");
    }

    @Test
    void meRejectsExpiredAccessToken() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(expiredAccessToken());

        ResponseEntity<String> response = restTemplate.exchange(
            "/auth/me",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            String.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).contains("authentication_failed");
    }

    @Test
    void meRejectsNonAccessTokenType() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(signedAccessTokenWithType("refresh", Instant.now().plusSeconds(900)));

        ResponseEntity<String> response = restTemplate.exchange(
            "/auth/me",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            String.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).contains("authentication_failed");
    }

    @Test
    void refreshRotatesRefreshToken() {
        register("refresh@example.com", "Password123!");
        AuthTokenResponse tokens = login("refresh@example.com", "Password123!").getBody();

        ResponseEntity<AuthTokenResponse> response = restTemplate.postForEntity(
            "/auth/refresh",
            Map.of("refreshToken", tokens.refreshToken()),
            AuthTokenResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().accessToken()).isNotBlank();
        assertThat(response.getBody().refreshToken()).isNotBlank();
        assertThat(response.getBody().refreshToken()).isNotEqualTo(tokens.refreshToken());
        assertThat(response.getBody().tokenType()).isEqualTo("Bearer");
    }

    @Test
    void refreshRejectsRevokedToken() {
        register("revoked@example.com", "Password123!");
        AuthTokenResponse tokens = login("revoked@example.com", "Password123!").getBody();

        ResponseEntity<AuthTokenResponse> firstRefresh = restTemplate.postForEntity(
            "/auth/refresh",
            Map.of("refreshToken", tokens.refreshToken()),
            AuthTokenResponse.class
        );
        ResponseEntity<String> secondRefresh = restTemplate.postForEntity(
            "/auth/refresh",
            Map.of("refreshToken", tokens.refreshToken()),
            String.class
        );

        assertThat(firstRefresh.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(secondRefresh.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(secondRefresh.getBody()).contains("authentication_failed");
    }

    @Test
    void refreshTokenReuseRevokesAllUserRefreshTokens() {
        register("reuse@example.com", "Password123!");
        AuthTokenResponse originalTokens = login("reuse@example.com", "Password123!").getBody();
        AuthTokenResponse secondSessionTokens = login(
            "reuse@example.com",
            "Password123!"
        ).getBody();
        ResponseEntity<AuthTokenResponse> rotated = restTemplate.postForEntity(
            "/auth/refresh",
            Map.of("refreshToken", originalTokens.refreshToken()),
            AuthTokenResponse.class
        );

        ResponseEntity<String> reusedOriginalRefresh = restTemplate.postForEntity(
            "/auth/refresh",
            Map.of("refreshToken", originalTokens.refreshToken()),
            String.class
        );
        ResponseEntity<String> rotatedRefreshAfterReuse = restTemplate.postForEntity(
            "/auth/refresh",
            Map.of("refreshToken", rotated.getBody().refreshToken()),
            String.class
        );
        ResponseEntity<String> secondSessionRefreshAfterReuse = restTemplate.postForEntity(
            "/auth/refresh",
            Map.of("refreshToken", secondSessionTokens.refreshToken()),
            String.class
        );

        assertThat(rotated.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(reusedOriginalRefresh.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(reusedOriginalRefresh.getBody()).contains("authentication_failed");
        assertThat(rotatedRefreshAfterReuse.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(rotatedRefreshAfterReuse.getBody()).contains("authentication_failed");
        assertThat(secondSessionRefreshAfterReuse.getStatusCode()).isEqualTo(
            HttpStatus.UNAUTHORIZED
        );
        assertThat(secondSessionRefreshAfterReuse.getBody()).contains("authentication_failed");
    }

    @Test
    void refreshRejectsExpiredToken() {
        register("expired-refresh@example.com", "Password123!");
        AuthTokenResponse tokens = login("expired-refresh@example.com", "Password123!").getBody();
        var refreshToken = refreshTokenRepository
            .findByTokenHash(refreshTokenService.hash(tokens.refreshToken()))
            .orElseThrow();
        refreshToken.setExpiresAt(Instant.now().minusSeconds(1));
        refreshTokenRepository.save(refreshToken);

        ResponseEntity<String> response = restTemplate.postForEntity(
            "/auth/refresh",
            Map.of("refreshToken", tokens.refreshToken()),
            String.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).contains("authentication_failed");
    }

    @Test
    void refreshRejectsLockedUser() {
        register("locked-refresh@example.com", "Password123!");
        AuthTokenResponse tokens = login("locked-refresh@example.com", "Password123!").getBody();
        User user = userRepository.findByEmail("locked-refresh@example.com").orElseThrow();
        user.setStatus(UserStatus.LOCKED);
        userRepository.save(user);

        ResponseEntity<String> response = restTemplate.postForEntity(
            "/auth/refresh",
            Map.of("refreshToken", tokens.refreshToken()),
            String.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).contains("authentication_failed");
    }

    @Test
    void logoutRevokesRefreshToken() {
        register("logout@example.com", "Password123!");
        AuthTokenResponse tokens = login("logout@example.com", "Password123!").getBody();

        ResponseEntity<String> logout = restTemplate.postForEntity(
            "/auth/logout",
            Map.of("refreshToken", tokens.refreshToken()),
            String.class
        );
        ResponseEntity<String> refreshAfterLogout = restTemplate.postForEntity(
            "/auth/refresh",
            Map.of("refreshToken", tokens.refreshToken()),
            String.class
        );

        assertThat(logout.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(logout.getBody()).contains("logout successful");
        assertThat(refreshAfterLogout.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(refreshAfterLogout.getBody()).contains("authentication_failed");
    }

    @Test
    void logoutAllRevokesAllRefreshTokensForCurrentUser() {
        register("logout-all@example.com", "Password123!");
        AuthTokenResponse firstTokens = login("logout-all@example.com", "Password123!").getBody();
        AuthTokenResponse secondTokens = login("logout-all@example.com", "Password123!").getBody();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(firstTokens.accessToken());
        ResponseEntity<String> logoutAll = restTemplate.exchange(
            "/auth/logout-all",
            HttpMethod.POST,
            new HttpEntity<>(headers),
            String.class
        );
        ResponseEntity<String> firstRefreshAfterLogoutAll = restTemplate.postForEntity(
            "/auth/refresh",
            Map.of("refreshToken", firstTokens.refreshToken()),
            String.class
        );
        ResponseEntity<String> secondRefreshAfterLogoutAll = restTemplate.postForEntity(
            "/auth/refresh",
            Map.of("refreshToken", secondTokens.refreshToken()),
            String.class
        );

        assertThat(logoutAll.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(logoutAll.getBody()).contains("logout-all successful");
        assertThat(firstRefreshAfterLogoutAll.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(firstRefreshAfterLogoutAll.getBody()).contains("authentication_failed");
        assertThat(secondRefreshAfterLogoutAll.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(secondRefreshAfterLogoutAll.getBody()).contains("authentication_failed");
    }

    @Test
    void changePasswordRequiresCurrentPasswordAndRevokesRefreshTokens() {
        register("change-password@example.com", "Password123!");
        AuthTokenResponse tokens = login("change-password@example.com", "Password123!").getBody();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(tokens.accessToken());
        ResponseEntity<String> wrongCurrentPassword = restTemplate.exchange(
            "/auth/change-password",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of("currentPassword", "Wrong123!", "newPassword", "NewPassword123!"),
                headers
            ),
            String.class
        );
        ResponseEntity<String> changedPassword = restTemplate.exchange(
            "/auth/change-password",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of("currentPassword", "Password123!", "newPassword", "NewPassword123!"),
                headers
            ),
            String.class
        );
        ResponseEntity<String> refreshAfterPasswordChange = restTemplate.postForEntity(
            "/auth/refresh",
            Map.of("refreshToken", tokens.refreshToken()),
            String.class
        );
        ResponseEntity<AuthTokenResponse> oldPasswordLogin = restTemplate.postForEntity(
            "/auth/login",
            Map.of("email", "change-password@example.com", "password", "Password123!"),
            AuthTokenResponse.class
        );
        ResponseEntity<AuthTokenResponse> newPasswordLogin = restTemplate.postForEntity(
            "/auth/login",
            Map.of("email", "change-password@example.com", "password", "NewPassword123!"),
            AuthTokenResponse.class
        );

        assertThat(wrongCurrentPassword.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(changedPassword.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(changedPassword.getBody()).contains("password changed");
        assertThat(refreshAfterPasswordChange.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(refreshAfterPasswordChange.getBody()).contains("authentication_failed");
        assertThat(oldPasswordLogin.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(newPasswordLogin.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void concurrentRefreshCanConsumeTheOriginalTokenOnlyOnce() throws Exception {
        register("concurrent-refresh@example.com", "Password123!");
        var original = login("concurrent-refresh@example.com", "Password123!").getBody();
        var barrier = new java.util.concurrent.CyclicBarrier(2);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<HttpStatus> refresh = () -> {
                barrier.await(5, java.util.concurrent.TimeUnit.SECONDS);
                var response = restTemplate.postForEntity(
                    "/auth/refresh",
                    Map.of("refreshToken", original.refreshToken()),
                    String.class
                );
                return HttpStatus.valueOf(response.getStatusCode().value());
            };
            var first = executor.submit(refresh);
            var second = executor.submit(refresh);
            assertThat(
                java.util.List.of(
                    first.get(15, java.util.concurrent.TimeUnit.SECONDS),
                    second.get(15, java.util.concurrent.TimeUnit.SECONDS)
                )
            ).containsExactlyInAnyOrder(HttpStatus.OK, HttpStatus.UNAUTHORIZED);
        }
    }

    @Test
    void forgotPasswordIssuesOneTimeResetToken() {
        register("reset@example.com", "Password123!");
        AuthTokenResponse tokens = login("reset@example.com", "Password123!").getBody();
        ResponseEntity<String> resetRequest = restTemplate.postForEntity(
            "/auth/forgot-password",
            Map.of("email", "reset@example.com"),
            String.class
        );
        String resetToken = deliveredCode("reset@example.com", "password reset");
        assertThat(resetRequest.getBody()).doesNotContain(resetToken);

        ResponseEntity<String> reset = restTemplate.postForEntity(
            "/auth/reset-password",
            Map.of("token", resetToken, "newPassword", "ResetPassword123!"),
            String.class
        );
        ResponseEntity<String> reusedReset = restTemplate.postForEntity(
            "/auth/reset-password",
            Map.of("token", resetToken, "newPassword", "AnotherReset123!"),
            String.class
        );
        ResponseEntity<String> refreshAfterReset = restTemplate.postForEntity(
            "/auth/refresh",
            Map.of("refreshToken", tokens.refreshToken()),
            String.class
        );
        ResponseEntity<AuthTokenResponse> oldPasswordLogin = login(
            "reset@example.com",
            "Password123!"
        );
        ResponseEntity<AuthTokenResponse> newPasswordLogin = login(
            "reset@example.com",
            "ResetPassword123!"
        );

        assertThat(resetRequest.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(reset.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(reset.getBody()).contains("password reset complete");
        assertThat(reusedReset.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(refreshAfterReset.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(oldPasswordLogin.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(newPasswordLogin.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void emailVerificationMarksUserVerifiedAndRejectsTokenReuse() {
        register("verify@example.com", "Password123!");
        ResponseEntity<String> verificationRequest = restTemplate.postForEntity(
            "/auth/email-verification/request",
            Map.of("email", "verify@example.com"),
            String.class
        );
        String verificationToken = deliveredCode("verify@example.com", "email verification");
        assertThat(verificationRequest.getBody()).doesNotContain(verificationToken);

        ResponseEntity<String> verified = restTemplate.postForEntity(
            "/auth/email-verification/confirm",
            Map.of("token", verificationToken),
            String.class
        );
        ResponseEntity<String> reusedVerification = restTemplate.postForEntity(
            "/auth/email-verification/confirm",
            Map.of("token", verificationToken),
            String.class
        );

        User user = userRepository.findByEmail("verify@example.com").orElseThrow();
        assertThat(verificationRequest.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(verified.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(verified.getBody()).contains("email verified");
        assertThat(user.isEmailVerified()).isTrue();
        assertThat(reusedVerification.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void cleanupDeletesOnlyExpiredRefreshTokens() {
        register("cleanup@example.com", "Password123!");
        AuthTokenResponse expiredTokens = login("cleanup@example.com", "Password123!").getBody();
        AuthTokenResponse activeTokens = login("cleanup@example.com", "Password123!").getBody();
        var expiredRefreshToken = refreshTokenRepository
            .findByTokenHash(refreshTokenService.hash(expiredTokens.refreshToken()))
            .orElseThrow();
        var activeRefreshToken = refreshTokenRepository
            .findByTokenHash(refreshTokenService.hash(activeTokens.refreshToken()))
            .orElseThrow();
        expiredRefreshToken.setExpiresAt(Instant.now().minusSeconds(1));
        refreshTokenRepository.save(expiredRefreshToken);

        long deletedCount = refreshTokenService.deleteExpired();

        assertThat(deletedCount).isEqualTo(1);
        assertThat(refreshTokenRepository.findById(expiredRefreshToken.getId())).isEmpty();
        assertThat(refreshTokenRepository.findById(activeRefreshToken.getId())).isPresent();
    }

    private RegisterResponse register(String email, String password) {
        return restTemplate
            .postForEntity(
                "/auth/register",
                Map.of("email", email, "password", password),
                RegisterResponse.class
            )
            .getBody();
    }

    private ResponseEntity<AuthTokenResponse> login(String email, String password) {
        return restTemplate.postForEntity(
            "/auth/login",
            Map.of("email", email, "password", password),
            AuthTokenResponse.class
        );
    }

    private String tokenFromMessage(String body) {
        assertThat(body).isNotBlank();
        return body.substring(body.lastIndexOf(' ') + 1).replace("\"}", "");
    }

    private String expiredAccessToken() {
        return signedAccessTokenWithType("access", Instant.now().minusSeconds(300));
    }

    private String signedAccessTokenWithType(String tokenType, Instant expiresAt) {
        long ttlSeconds = expiresAt.getEpochSecond() - Instant.now().getEpochSecond();
        return new JwtAccessTokenService(
            "change_me",
            "voltcanary-identity",
            "voltcanary-api"
        ).create(
            UUID.randomUUID().toString(),
            "expired@example.com",
            UserRole.USER,
            ttlSeconds,
            tokenType
        );
    }

    private void assertAccessTokenClaims(String token) {
        try {
            JWTClaimsSet claims = SignedJWT.parse(token).getJWTClaimsSet();

            assertThat(claims.getIssuer()).isEqualTo("voltcanary-identity");
            assertThat(claims.getAudience()).contains("voltcanary-api");
            assertThat(claims.getJWTID()).isNotBlank();
            assertThat(claims.getStringClaim("typ")).isEqualTo("access");
            assertThat(SignedJWT.parse(token).getHeader().getAlgorithm()).isEqualTo(
                JWSAlgorithm.RS256
            );
            assertThat(SignedJWT.parse(token).getHeader().getKeyID()).isEqualTo(
                JwtAccessTokenService.DEV_KEY_ID
            );
        } catch (Exception exception) {
            throw new AssertionError("Failed to parse access token", exception);
        }
    }
}
