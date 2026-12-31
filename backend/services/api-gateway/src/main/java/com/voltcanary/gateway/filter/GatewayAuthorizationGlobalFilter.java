package com.voltcanary.gateway.filter;

import com.voltcanary.common.security.JwtAccessTokenClaims;
import com.voltcanary.common.security.UserRole;
import com.voltcanary.gateway.config.GatewayHeaders;
import com.voltcanary.gateway.error.GatewayErrorResponseWriter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
@Slf4j
public class GatewayAuthorizationGlobalFilter implements GlobalFilter, Ordered {

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getPath().pathWithinApplication().value();
        if (path.startsWith("/auth/admin/") && !hasRole(exchange, UserRole.ADMIN)) {
            String correlationId = exchange
                .getRequest()
                .getHeaders()
                .getFirst(GatewayHeaders.CORRELATION_ID);
            log.warn(
                "securityEvent=authorization_rejected correlationId={} requiredRole=ADMIN path={}",
                correlationId,
                path
            );
            return GatewayErrorResponseWriter.write(
                exchange,
                HttpStatus.FORBIDDEN,
                "forbidden",
                "Insufficient permissions"
            );
        }
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() {
        return GatewayFilterOrder.AUTHORIZATION;
    }

    private boolean hasRole(ServerWebExchange exchange, UserRole requiredRole) {
        JwtAccessTokenClaims claims = exchange.getAttribute(
            JwtAuthenticationGlobalFilter.VERIFIED_USER_ATTRIBUTE
        );
        return claims != null && claims.role() == requiredRole;
    }
}
