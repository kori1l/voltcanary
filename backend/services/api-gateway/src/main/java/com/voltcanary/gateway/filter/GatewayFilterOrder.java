package com.voltcanary.gateway.filter;

import org.springframework.core.Ordered;

final class GatewayFilterOrder {

    static final int CORRELATION = Ordered.HIGHEST_PRECEDENCE;
    static final int RATE_LIMIT = CORRELATION + 1;
    static final int AUTHENTICATION = RATE_LIMIT + 1;
    static final int AUTHORIZATION = AUTHENTICATION + 1;
    static final int DOWNSTREAM_FAILURE = Ordered.LOWEST_PRECEDENCE;
    static final int METRICS = DOWNSTREAM_FAILURE - 1;
    static final int CORS_PREFLIGHT = Ordered.HIGHEST_PRECEDENCE - 1;
    static final int DASHBOARD_DELIVERY = -2;

    private GatewayFilterOrder() {}
}
