package com.voltcanary.gateway.filter;

import com.voltcanary.common.security.JwtAccessTokenClaims;
import com.voltcanary.common.security.JwtAccessTokenService;
import com.voltcanary.gateway.config.GatewayHeaders;
import com.voltcanary.gateway.error.GatewayErrorResponseWriter;
import java.util.Locale;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
@RequiredArgsConstructor
@Slf4j
public class JwtAuthenticationGlobalFilter implements GlobalFilter, Ordered {

    public static final String USER_ID_HEADER = "X-User-Id";
    public static final String USER_EMAIL_HEADER = "X-User-Email";
    public static final String USER_ROLE_HEADER = "X-User-Role";
    public static final String VERIFIED_USER_ATTRIBUTE = JwtAccessTokenClaims.class.getName();

    private static final Set<String> PUBLIC_PATHS = Set.of(
        "/auth/register",
        "/auth/login",
        "/auth/refresh",
        "/auth/logout",
        "/auth/forgot-password",
        "/auth/reset-password",
        "/auth/email-verification/request",
        "/auth/email-verification/confirm",
        "/actuator/health",
        "/actuator/info",
        "/internal/ping"
    );

    private static final Set<String> PUBLIC_PATH_PREFIXES = Set.of(
        "/ingestion/readings",
        "/ingestion/imports/readings"
    );

    private final JwtAccessTokenService accessTokenService;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (isPublic(exchange)) {
            return chain.filter(stripUserHeaders(exchange));
        }

        String authorization = exchange.getRequest().getHeaders().getFirst("Authorization");
        if (authorization == null || authorization.isBlank()) {
            return unauthorized(exchange, "missing_token");
        }
        if (!authorization.startsWith("Bearer ")) {
            return unauthorized(exchange, "malformed_authorization_header");
        }

        JwtAccessTokenClaims claims;
        try {
            claims = accessTokenService.validate(authorization.substring("Bearer ".length()));
        } catch (IllegalArgumentException rejected) {
            return unauthorized(exchange, authFailureReason(rejected));
        }
        String userId = claims.subject();
        String userEmail = claims.email();
        var userRole = claims.role();
        ServerWebExchange authenticatedExchange = exchange
            .mutate()
            .request(request ->
                request.headers(headers -> {
                    headers.remove(USER_ID_HEADER);
                    headers.remove(USER_EMAIL_HEADER);
                    headers.remove(USER_ROLE_HEADER);
                    headers.remove("X-Organization-Agent-Proof");
                    headers.remove("X-Organization-Agent-Request");
                    headers.remove("X-Workspace-Id");
                    headers.remove("X-Account-Id");
                    headers.remove("X-Resource-Capabilities");
                    headers.remove("X-Authorization-Fingerprint");
                    headers.set(USER_ID_HEADER, userId);
                    headers.set(USER_EMAIL_HEADER, userEmail);
                    headers.set(USER_ROLE_HEADER, userRole.name());
                })
            )
            .build();
        authenticatedExchange.getAttributes().put(VERIFIED_USER_ATTRIBUTE, claims);
        return chain.filter(authenticatedExchange);
    }

    @Override
    public int getOrder() {
        return GatewayFilterOrder.AUTHENTICATION;
    }

    private boolean isPublic(ServerWebExchange exchange) {
        if (exchange.getRequest().getMethod() == HttpMethod.OPTIONS) {
            return true;
        }
        String path = exchange.getRequest().getPath().pathWithinApplication().value();
        if (path.matches("/auth/browser/[0-9a-fA-F-]{36}/(?:login|refresh|logout)")) {
            return true;
        }
        return (
            PUBLIC_PATHS.contains(path) || PUBLIC_PATH_PREFIXES.stream().anyMatch(path::startsWith)
        );
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange, String reason) {
        String correlationId = exchange
            .getRequest()
            .getHeaders()
            .getFirst(GatewayHeaders.CORRELATION_ID);
        log.warn(
            "securityEvent=authentication_rejected correlationId={} reason={} path={}",
            correlationId,
            reason,
            exchange.getRequest().getURI().getPath()
        );
        return GatewayErrorResponseWriter.write(
            exchange,
            HttpStatus.UNAUTHORIZED,
            "unauthorized",
            "Authentication is required"
        );
    }

    private String authFailureReason(IllegalArgumentException exception) {
        String message = exception.getMessage();
        if (message == null || message.isBlank()) {
            return "invalid_token";
        }
        String normalized = message.toLowerCase(Locale.ROOT);
        if (normalized.contains("expired")) {
            return "expired_token";
        }
        if (normalized.contains("signature")) {
            return "invalid_signature";
        }
        if (normalized.contains("parse") || normalized.contains("invalid access token")) {
            return "malformed_token";
        }
        return "invalid_token";
    }

    private ServerWebExchange stripUserHeaders(ServerWebExchange exchange) {
        return exchange
            .mutate()
            .request(request ->
                request.headers(headers -> {
                    headers.remove(USER_ID_HEADER);
                    headers.remove(USER_EMAIL_HEADER);
                    headers.remove(USER_ROLE_HEADER);
                    headers.remove("X-Organization-Agent-Proof");
                    headers.remove("X-Organization-Agent-Request");
                    headers.remove("X-Workspace-Id");
                    headers.remove("X-Account-Id");
                    headers.remove("X-Resource-Capabilities");
                    headers.remove("X-Authorization-Fingerprint");
                })
            )
            .build();
    }
}
