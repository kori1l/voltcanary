package com.voltcanary.gateway.filter;

import com.voltcanary.gateway.config.GatewayHeaders;
import com.voltcanary.gateway.error.GatewayErrorResponseWriter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
@RequiredArgsConstructor
@Slf4j
public class DownstreamFailureGlobalFilter implements GlobalFilter, Ordered {

    private static final String UNMATCHED_ROUTE = "unmatched";

    private final MeterRegistry meterRegistry;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return chain.filter(exchange).onErrorResume(exception -> {
            if (exception instanceof ResponseStatusException) {
                return Mono.error(exception);
            }
            if (exchange.getResponse().isCommitted()) {
                return Mono.error(exception);
            }

            String correlationId = exchange
                .getRequest()
                .getHeaders()
                .getFirst(GatewayHeaders.CORRELATION_ID);
            log.warn(
                "downstreamFailure correlationId={} path={} reason={}",
                correlationId,
                exchange.getRequest().getURI().getPath(),
                exception.getClass().getSimpleName()
            );
            if (meterRegistry != null) {
                meterRegistry
                    .counter(
                        "voltcanary.gateway.downstream.failures",
                        "route",
                        routeId(exchange),
                        "reason",
                        exception.getClass().getSimpleName()
                    )
                    .increment();
            }

            return GatewayErrorResponseWriter.write(
                exchange,
                HttpStatus.SERVICE_UNAVAILABLE,
                "downstream_unavailable",
                "Downstream service is unavailable"
            );
        });
    }

    /** Request paths contain identifiers and would create a new time series for each of them. */
    private static String routeId(ServerWebExchange exchange) {
        Route route = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
        return route == null ? UNMATCHED_ROUTE : route.getId();
    }

    @Override
    public int getOrder() {
        return GatewayFilterOrder.DOWNSTREAM_FAILURE;
    }
}
