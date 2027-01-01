package com.voltcanary.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.gateway.filter.DownstreamFailureGlobalFilter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.ConnectException;
import java.net.URI;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

class DownstreamFailureMetricTest {

    private static final String METRIC = "voltcanary.gateway.downstream.failures";
    private static final String ROUTE = "device-service";

    @Test
    void failuresOfOneRouteShareOneSeriesWhateverThePath() {
        var meters = new SimpleMeterRegistry();
        var filter = new DownstreamFailureGlobalFilter(meters);
        for (int request = 0; request < 2; request++) {
            var exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/devices/" + UUID.randomUUID())
            );
            exchange.getAttributes().put(
                ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR,
                Route.async()
                    .id(ROUTE)
                    .uri(URI.create("http://localhost:1"))
                    .predicate(ignored -> true)
                    .build()
            );
            filter.filter(exchange, ignored -> Mono.error(new ConnectException("down"))).block();
        }
        assertThat(meters.find(METRIC).counters()).hasSize(1);
        assertThat(meters.get(METRIC).tag("route", ROUTE).counter().count()).isEqualTo(2);
    }
}
