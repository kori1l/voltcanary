package com.voltcanary.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voltcanary.common.security.JwtAccessTokenClaims;
import com.voltcanary.common.security.JwtAccessTokenService;
import com.voltcanary.common.security.UserRole;
import com.voltcanary.gateway.config.GatewayCorsProperties;
import com.voltcanary.gateway.config.GatewayJwtProperties;
import com.voltcanary.gateway.config.GatewayRateLimitProperties;
import com.voltcanary.gateway.config.GatewayRuntimeConfiguration;
import com.voltcanary.gateway.filter.CorsPreflightGlobalFilter;
import com.voltcanary.gateway.filter.DownstreamFailureGlobalFilter;
import com.voltcanary.gateway.filter.GatewayAuthorizationGlobalFilter;
import com.voltcanary.gateway.filter.GatewayRateLimitGlobalFilter;
import com.voltcanary.gateway.filter.JwtAuthenticationGlobalFilter;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "app.jwt.key-id=dev-rsa",
        "app.jwt.public-keys=dev-rsa=" + JwtAccessTokenService.DEV_PUBLIC_KEY,
        "app.gateway.rate-limit.redis-enabled=false",
        "management.health.redis.enabled=false",
        "spring.main.web-application-type=reactive",
        "spring.autoconfigure.exclude=org.springframework.cloud.gateway.config.GatewayClassPathWarningAutoConfiguration," +
            "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration," +
            "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration," +
            "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration," +
            "org.springframework.boot.tomcat.autoconfigure.servlet.TomcatServletWebServerAutoConfiguration," +
            "org.springframework.boot.webmvc.autoconfigure.DispatcherServletAutoConfiguration," +
            "org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration," +
            "org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration," +
            "org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration," +
            "org.springframework.boot.security.autoconfigure.actuate.web.servlet.ManagementWebSecurityAutoConfiguration," +
            "org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration," +
            "org.springframework.boot.security.autoconfigure.web.reactive.ReactiveWebSecurityAutoConfiguration," +
            "org.springframework.boot.security.autoconfigure.actuate.web.reactive.ReactiveManagementWebSecurityAutoConfiguration," +
            "org.springframework.boot.security.autoconfigure.ReactiveUserDetailsServiceAutoConfiguration," +
            "org.springframework.boot.autoconfigure.security.oauth2.client.reactive.ReactiveOAuth2ClientAutoConfiguration," +
            "org.springframework.boot.autoconfigure.security.oauth2.client.reactive.ReactiveOAuth2ClientWebSecurityAutoConfiguration," +
            "org.springframework.boot.autoconfigure.security.oauth2.resource.reactive.ReactiveOAuth2ResourceServerAutoConfiguration",
        "spring.cloud.gateway.server.webflux.routes[0].id=auth-test",
        "spring.cloud.gateway.server.webflux.routes[0].uri=forward:/internal/ping",
        "spring.cloud.gateway.server.webflux.routes[0].predicates[0]=Path=/auth/login",
        "spring.cloud.gateway.server.webflux.routes[1].id=auth-register-test",
        "spring.cloud.gateway.server.webflux.routes[1].uri=forward:/internal/ping",
        "spring.cloud.gateway.server.webflux.routes[1].predicates[0]=Path=/auth/register",
        "spring.cloud.gateway.server.webflux.routes[2].id=auth-refresh-test",
        "spring.cloud.gateway.server.webflux.routes[2].uri=forward:/internal/ping",
        "spring.cloud.gateway.server.webflux.routes[2].predicates[0]=Path=/auth/refresh",
        "spring.cloud.gateway.server.webflux.routes[3].id=auth-reset-test",
        "spring.cloud.gateway.server.webflux.routes[3].uri=forward:/internal/ping",
        "spring.cloud.gateway.server.webflux.routes[3].predicates[0]=Path=/auth/reset-password",
        "spring.cloud.gateway.server.webflux.routes[4].id=auth-email-verification-test",
        "spring.cloud.gateway.server.webflux.routes[4].uri=forward:/internal/ping",
        "spring.cloud.gateway.server.webflux.routes[4].predicates[0]=Path=/auth/email-verification/confirm",
        "spring.cloud.gateway.server.webflux.routes[5].id=devices-test",
        "spring.cloud.gateway.server.webflux.routes[5].uri=forward:/internal/ping",
        "spring.cloud.gateway.server.webflux.routes[5].predicates[0]=Path=/devices",
        "spring.cloud.gateway.server.webflux.routes[6].id=devices-correlation-test",
        "spring.cloud.gateway.server.webflux.routes[6].uri=forward:/internal/ping",
        "spring.cloud.gateway.server.webflux.routes[6].predicates[0]=Path=/devices/correlation",
        "spring.cloud.gateway.server.webflux.routes[7].id=ingestion-readings-test",
        "spring.cloud.gateway.server.webflux.routes[7].uri=forward:/internal/ping",
        "spring.cloud.gateway.server.webflux.routes[7].predicates[0]=Path=/ingestion/readings",
        "spring.cloud.gateway.server.webflux.routes[8].id=dashboard-delivery-test",
        "spring.cloud.gateway.server.webflux.routes[8].uri=forward:/internal/ping",
        "spring.cloud.gateway.server.webflux.routes[8].predicates[0]=Path=/dashboards/delivery-test",
    }
)
@AutoConfigureWebTestClient
class ApiGatewaySmokeTest {

    /** A fixed time, so two requests cannot fall into two windows. */
    private static final Clock CLOCK = Clock.fixed(
        Instant.parse("2026-01-01T00:00:00Z"),
        ZoneOffset.UTC
    );

    @Autowired
    private WebTestClient webTestClient;

    @Test
    void dashboardEvidenceUsesPrivateDeliveryHeaders() {
        webTestClient
            .get()
            .uri("/dashboards/delivery-test")
            .header(
                HttpHeaders.AUTHORIZATION,
                "Bearer " + jwt(UUID.randomUUID().toString(), "delivery@example.com", "USER")
            )
            .exchange()
            .expectStatus()
            .isOk()
            .expectHeader()
            .valueEquals("Cache-Control", "no-store")
            .expectHeader()
            .doesNotExist("Content-Encoding")
            .expectBody(Void.class);
    }

    @Test
    void contextLoads() {}

    @Test
    void healthEndpointReturns200() {
        webTestClient
            .get()
            .uri("/actuator/health")
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(Void.class);
    }

    @Test
    void internalPingReturns200() {
        webTestClient
            .get()
            .uri("/internal/ping")
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(Void.class);
    }

    @Test
    void authLoginIsPublicAndGetsCorrelationId() {
        webTestClient
            .post()
            .uri("/auth/login")
            .exchange()
            .expectStatus()
            .isEqualTo(405)
            .expectHeader()
            .exists("X-Correlation-Id")
            .expectBody(Void.class);
    }

    @Test
    void authRegisterIsPublicAndGetsCorrelationId() {
        webTestClient
            .post()
            .uri("/auth/register")
            .exchange()
            .expectStatus()
            .isEqualTo(405)
            .expectHeader()
            .exists("X-Correlation-Id")
            .expectBody(Void.class);
    }

    @Test
    void authRefreshIsPublicAndGetsCorrelationId() {
        webTestClient
            .post()
            .uri("/auth/refresh")
            .exchange()
            .expectStatus()
            .isEqualTo(405)
            .expectHeader()
            .exists("X-Correlation-Id")
            .expectBody(Void.class);
    }

    @Test
    void authRecoveryEndpointsArePublic() {
        webTestClient
            .post()
            .uri("/auth/reset-password")
            .exchange()
            .expectStatus()
            .isEqualTo(405)
            .expectBody(Void.class);
        webTestClient
            .post()
            .uri("/auth/email-verification/confirm")
            .exchange()
            .expectStatus()
            .isEqualTo(405)
            .expectBody(Void.class);
    }

    @Test
    void devicesWithoutTokenReturns401() {
        webTestClient
            .get()
            .uri("/devices")
            .exchange()
            .expectStatus()
            .isUnauthorized()
            .expectBody(String.class)
            .value(body -> assertThat(body).contains("\"code\":\"unauthorized\""));
    }

    @Test
    void devicesWithMalformedTokenReturns401() {
        webTestClient
            .get()
            .uri("/devices")
            .header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt")
            .exchange()
            .expectStatus()
            .isUnauthorized()
            .expectBody(Void.class);
    }

    @Test
    void devicesWithExpiredTokenReturns401() {
        webTestClient
            .get()
            .uri("/devices")
            .header(
                HttpHeaders.AUTHORIZATION,
                "Bearer " + jwt(UUID.randomUUID().toString(), "gateway@example.com", "USER", -60)
            )
            .exchange()
            .expectStatus()
            .isUnauthorized()
            .expectBody(Void.class);
    }

    @Test
    void devicesWithMissingSubjectTokenReturns401() {
        webTestClient
            .get()
            .uri("/devices")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt(null, "gateway@example.com", "USER"))
            .exchange()
            .expectStatus()
            .isUnauthorized()
            .expectBody(Void.class);
    }

    @Test
    void devicesWithMissingEmailTokenReturns401() {
        webTestClient
            .get()
            .uri("/devices")
            .header(
                HttpHeaders.AUTHORIZATION,
                "Bearer " + jwt(UUID.randomUUID().toString(), null, "USER")
            )
            .exchange()
            .expectStatus()
            .isUnauthorized()
            .expectBody(Void.class);
    }

    @Test
    void devicesWithMissingRoleTokenReturns401() {
        webTestClient
            .get()
            .uri("/devices")
            .header(
                HttpHeaders.AUTHORIZATION,
                "Bearer " + jwt(UUID.randomUUID().toString(), "gateway@example.com", null)
            )
            .exchange()
            .expectStatus()
            .isUnauthorized()
            .expectBody(Void.class);
    }

    @Test
    void devicesWithTokenPassesThroughAndKeepsCorrelationId() {
        webTestClient
            .get()
            .uri("/devices")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt())
            .header("X-Correlation-Id", "test-correlation-id")
            .exchange()
            .expectStatus()
            .isOk()
            .expectHeader()
            .valueEquals("X-Correlation-Id", "test-correlation-id")
            .expectBody(Void.class);
    }

    @Test
    void aFailureBehindTheFilterIsNotReportedAsARejectedToken() {
        var filter = new JwtAuthenticationGlobalFilter(
            new GatewayRuntimeConfiguration().accessTokenService(new GatewayJwtProperties())
        );
        var exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/devices").header("Authorization", "Bearer " + jwt())
        );
        var defect = new IllegalStateException("defect behind the filter");

        assertThatThrownBy(() ->
            filter.filter(exchange, ignored -> {
                throw defect;
            })
        ).isSameAs(defect);
        assertThat(exchange.getResponse().getStatusCode()).isNull();
    }

    @Test
    void authenticatedRequestOverwritesSpoofedUserHeaders() {
        GatewayJwtProperties jwtProperties = new GatewayJwtProperties();
        jwtProperties.setKeyId(JwtAccessTokenService.DEV_KEY_ID);
        jwtProperties.setPublicKeys(
            JwtAccessTokenService.DEV_KEY_ID + "=" + JwtAccessTokenService.DEV_PUBLIC_KEY
        );
        jwtProperties.setIssuer("voltcanary-identity");
        jwtProperties.setAudience("voltcanary-api");
        JwtAuthenticationGlobalFilter filter = new JwtAuthenticationGlobalFilter(
            new GatewayRuntimeConfiguration().accessTokenService(jwtProperties)
        );
        AtomicReference<ServerWebExchange> forwardedExchange = new AtomicReference<>();
        GatewayFilterChain chain = exchange -> {
            forwardedExchange.set(exchange);
            return Mono.empty();
        };

        MockServerWebExchange exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/devices")
                .header(
                    HttpHeaders.AUTHORIZATION,
                    "Bearer " +
                        jwt("11111111-1111-1111-1111-111111111111", "actual@example.com", "ADMIN")
                )
                .header(JwtAuthenticationGlobalFilter.USER_ID_HEADER, "spoofed-user")
                .header(JwtAuthenticationGlobalFilter.USER_EMAIL_HEADER, "spoofed@example.com")
                .header(JwtAuthenticationGlobalFilter.USER_ROLE_HEADER, "SPOOFED")
        );

        filter.filter(exchange, chain).block();

        HttpHeaders headers = forwardedExchange.get().getRequest().getHeaders();
        assertThat(headers.getFirst(JwtAuthenticationGlobalFilter.USER_ID_HEADER)).isEqualTo(
            "11111111-1111-1111-1111-111111111111"
        );
        assertThat(headers.getFirst(JwtAuthenticationGlobalFilter.USER_EMAIL_HEADER)).isEqualTo(
            "actual@example.com"
        );
        assertThat(headers.getFirst(JwtAuthenticationGlobalFilter.USER_ROLE_HEADER)).isEqualTo(
            "ADMIN"
        );
        JwtAccessTokenClaims verified = forwardedExchange
            .get()
            .getAttribute(JwtAuthenticationGlobalFilter.VERIFIED_USER_ATTRIBUTE);
        assertThat(verified.role()).isEqualTo(UserRole.ADMIN);
        var authorized = new AtomicBoolean();
        var adminRoute = forwardedExchange
            .get()
            .mutate()
            .request(request -> request.path("/auth/admin/users"))
            .build();
        new GatewayAuthorizationGlobalFilter()
            .filter(adminRoute, request -> {
                authorized.set(true);
                return Mono.empty();
            })
            .block();
        assertThat(authorized.get()).isTrue();
    }

    @Test
    void ingestionReadingsAcceptCollectorBearerTokenWithoutUserJwt() {
        webTestClient
            .post()
            .uri("/ingestion/readings")
            .header(HttpHeaders.AUTHORIZATION, "Bearer vc_src_live_test")
            .header(HttpHeaders.CONTENT_TYPE, "application/json")
            .bodyValue(
                "{\"deviceId\":\"11111111-1111-1111-1111-111111111111\",\"sourceId\":\"plug-001\",\"metrics\":{\"activePowerW\":1}}"
            )
            .exchange()
            .expectStatus()
            .isEqualTo(405)
            .expectBody(Void.class);
    }

    @Test
    void corsAllowsFrontendOrigin() {
        CorsPreflightGlobalFilter filter = new CorsPreflightGlobalFilter(
            new GatewayCorsProperties()
        );
        MockServerWebExchange exchange = MockServerWebExchange.from(
            MockServerHttpRequest.options("/devices")
                .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
        );
        GatewayFilterChain chain = request -> Mono.empty();

        filter.filter(exchange, chain).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(
            exchange.getResponse().getHeaders().getFirst(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)
        ).isEqualTo("http://localhost:3000");
    }

    @Test
    void oversizedAuthRequestReturns413() {
        webTestClient
            .post()
            .uri("/auth/login")
            .header(HttpHeaders.CONTENT_TYPE, "application/json")
            .bodyValue("x".repeat(70000))
            .exchange()
            .expectStatus()
            .isEqualTo(HttpStatus.CONTENT_TOO_LARGE)
            .expectBody(String.class)
            .value(body -> assertThat(body).contains("\"code\":\"payload_too_large\""));
    }

    @Test
    void forgedForwardedHeaderDoesNotResetRateLimit() {
        var properties = new GatewayRateLimitProperties();
        properties.setAuthRequestsPerWindow(1);
        var filter = new GatewayRateLimitGlobalFilter(properties, Optional.empty(), CLOCK);
        var first = MockServerWebExchange.from(
            MockServerHttpRequest.post("/auth/login")
                .remoteAddress(new InetSocketAddress("127.0.0.1", 12345))
                .header("X-Forwarded-For", "192.0.2.1")
        );
        var second = MockServerWebExchange.from(
            MockServerHttpRequest.post("/auth/login")
                .remoteAddress(new InetSocketAddress("127.0.0.1", 12345))
                .header("X-Forwarded-For", "192.0.2.2")
        );
        filter.filter(first, exchange -> Mono.empty()).block();
        filter.filter(second, exchange -> Mono.empty()).block();
        assertThat(second.getResponse().getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }

    @Test
    void trustedProxyChainStopsAtFirstUntrustedAddressFromTheRight() {
        var properties = new GatewayRateLimitProperties();
        properties.setAuthRequestsPerWindow(1);
        properties.setTrustedProxyAddresses(List.of("127.0.0.1"));
        var filter = new GatewayRateLimitGlobalFilter(properties, Optional.empty(), CLOCK);
        for (int i = 0; i < 2; i++) {
            var request = MockServerWebExchange.from(
                MockServerHttpRequest.post("/auth/login")
                    .remoteAddress(new InetSocketAddress("127.0.0.1", 12345))
                    .header("X-Forwarded-For", "192.0.2." + (i + 1) + ", 198.51.100.1")
            );
            filter.filter(request, exchange -> Mono.empty()).block();
            if (i == 1) {
                assertThat(request.getResponse().getStatusCode()).isEqualTo(
                    HttpStatus.TOO_MANY_REQUESTS
                );
            }
        }
    }

    @Test
    void rateLimitReturns429AfterConfiguredLimit() {
        GatewayRateLimitProperties properties = new GatewayRateLimitProperties();
        properties.setAuthRequestsPerWindow(1);
        GatewayRateLimitGlobalFilter filter = new GatewayRateLimitGlobalFilter(
            properties,
            Optional.empty(),
            CLOCK
        );
        GatewayFilterChain chain = exchange -> Mono.empty();

        MockServerWebExchange first = MockServerWebExchange.from(
            MockServerHttpRequest.post("/auth/login").remoteAddress(
                new InetSocketAddress("127.0.0.1", 12345)
            )
        );
        MockServerWebExchange second = MockServerWebExchange.from(
            MockServerHttpRequest.post("/auth/login").remoteAddress(
                new InetSocketAddress("127.0.0.1", 12345)
            )
        );

        filter.filter(first, chain).block();
        filter.filter(second, chain).block();

        assertThat(second.getResponse().getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(second.getResponse().getBodyAsString().block()).contains(
            "\"code\":\"rate_limited\""
        );
    }

    @Test
    void adminRouteRequiresAdminRole() {
        GatewayAuthorizationGlobalFilter filter = new GatewayAuthorizationGlobalFilter();
        MockServerWebExchange userExchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/auth/admin/users")
                .header(JwtAuthenticationGlobalFilter.USER_ROLE_HEADER, "USER")
                .header("X-Correlation-Id", "admin-correlation-id")
        );

        filter.filter(userExchange, exchange -> Mono.empty()).block();

        assertThat(userExchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(userExchange.getResponse().getBodyAsString().block()).contains(
            "\"code\":\"forbidden\""
        );
    }

    @Test
    void adminRouteRejectsAnUnverifiedAdminHeader() {
        var request = MockServerWebExchange.from(
            MockServerHttpRequest.get("/auth/admin/users").header(
                JwtAuthenticationGlobalFilter.USER_ROLE_HEADER,
                "ADMIN"
            )
        );
        var forwarded = new AtomicBoolean();
        new GatewayAuthorizationGlobalFilter()
            .filter(request, exchange -> {
                forwarded.set(true);
                return Mono.empty();
            })
            .block();
        assertThat(forwarded.get()).isFalse();
        assertThat(request.getResponse().getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void metricsEndpointExposesGatewayRequestMetric() {
        webTestClient
            .get()
            .uri("/internal/ping")
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(Void.class);

        webTestClient
            .get()
            .uri("/actuator/metrics/voltcanary.gateway.requests")
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(String.class)
            .value(body -> assertThat(body).contains("voltcanary.gateway.requests"));
    }

    @Test
    void downstreamFailureReturns503Json() {
        DownstreamFailureGlobalFilter filter = new DownstreamFailureGlobalFilter(null);
        GatewayFilterChain failingChain = exchange ->
            Mono.error(new IllegalStateException("downstream failed"));
        MockServerWebExchange exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/devices").header(
                "X-Correlation-Id",
                "failure-correlation-id"
            )
        );

        filter.filter(exchange, failingChain).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(
            HttpStatus.SERVICE_UNAVAILABLE
        );
        assertThat(exchange.getResponse().getBodyAsString().block()).contains(
            "downstream_unavailable"
        );
    }

    private String jwt() {
        return jwt(UUID.randomUUID().toString(), "gateway@example.com", "USER");
    }

    private String jwt(String subject, String email, String role) {
        return jwt(subject, email, role, 900);
    }

    private String jwt(String subject, String email, String role, long ttlSeconds) {
        return new JwtAccessTokenService(
            "change_me",
            "voltcanary-identity",
            "voltcanary-api"
        ).create(subject, email, role == null ? null : UserRole.valueOf(role), ttlSeconds);
    }
}
