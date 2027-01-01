package com.voltcanary.gateway.filter;

import com.voltcanary.gateway.config.GatewayHeaders;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
@Slf4j
public class CorrelationIdGlobalFilter implements GlobalFilter, Ordered {

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String correlationId = getOrCreateCorrelationId(exchange);
        long startedAt = System.currentTimeMillis();

        ServerWebExchange mutatedExchange = exchange
            .mutate()
            .request(request ->
                request.headers(headers ->
                    headers.set(GatewayHeaders.CORRELATION_ID, correlationId)
                )
            )
            .build();

        mutatedExchange.getResponse().beforeCommit(() -> {
            mutatedExchange
                .getResponse()
                .getHeaders()
                .set(GatewayHeaders.CORRELATION_ID, correlationId);
            return Mono.empty();
        });

        return chain
            .filter(mutatedExchange)
            .doFinally(signalType -> logRequest(mutatedExchange, correlationId, startedAt));
    }

    @Override
    public int getOrder() {
        return GatewayFilterOrder.CORRELATION;
    }

    private String getOrCreateCorrelationId(ServerWebExchange exchange) {
        String existingCorrelationId = exchange
            .getRequest()
            .getHeaders()
            .getFirst(GatewayHeaders.CORRELATION_ID);
        if (existingCorrelationId == null || existingCorrelationId.isBlank()) {
            return UUID.randomUUID().toString();
        }
        return existingCorrelationId;
    }

    private void logRequest(ServerWebExchange exchange, String correlationId, long startedAt) {
        HttpStatusCode statusCode = exchange.getResponse().getStatusCode();
        long durationMs = System.currentTimeMillis() - startedAt;

        Route route = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);

        log.info(
            "correlationId={} method={} path={} status={} durationMs={} routeId={} downstreamUri={}",
            correlationId,
            exchange.getRequest().getMethod(),
            exchange.getRequest().getURI().getPath(),
            statusCode == null ? "UNKNOWN" : statusCode.value(),
            durationMs,
            route == null ? "unmatched" : route.getId(),
            route == null ? "unmatched" : route.getUri()
        );
    }
}
