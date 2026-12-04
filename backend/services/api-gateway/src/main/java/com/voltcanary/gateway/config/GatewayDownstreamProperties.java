package com.voltcanary.gateway.config;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.gateway.downstream-health")
@Getter
@Setter
public class GatewayDownstreamProperties {

    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(2);

    private Duration timeout = DEFAULT_TIMEOUT;
    private Map<String, String> services = new LinkedHashMap<>(
        Map.of(
            "identity-service",
            "http://localhost:8081",
            "device-service",
            "http://localhost:8082",
            "ingestion-service",
            "http://localhost:8083",
            "telemetry-service",
            "http://localhost:8084",
            "analytics-service",
            "http://localhost:8085",
            "alert-service",
            "http://localhost:8086",
            "simulator-service",
            "http://localhost:8087",
            "ai-agent-service",
            "http://localhost:8088"
        )
    );
}
