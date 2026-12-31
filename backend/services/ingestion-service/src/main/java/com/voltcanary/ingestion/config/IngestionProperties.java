package com.voltcanary.ingestion.config;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.ingestion")
@Getter
@Setter
public class IngestionProperties {

    private Instant minAcceptedTimestamp = Instant.parse("2020-01-01T00:00:00Z");
    private Duration maxFutureSkew = Duration.ofSeconds(30);
    private Duration maxBackfillAge = Duration.ofDays(30);
    private int maxMetricsPerReading = 100;
    private int maxReadingsPerBatch = 500;
    private int maxSourceIdLength = 255;
    private int maxMetricNameLength = 100;
    private Duration kafkaAckTimeout = Duration.ofSeconds(3);
    private Duration idempotencyTtl = Duration.ofHours(24);
    private Duration idempotencyLease = Duration.ofSeconds(30);
    private boolean rateLimitEnabled = true;
    private boolean redisRateLimitEnabled = true;
    private boolean multiReplicaMode = true;
    private boolean localCorrectnessStateEnabled = false;
    private Duration rateLimitWindow = Duration.ofMinutes(1);
    private int sourceRequestsPerWindow = 600;
    private int deviceRequestsPerWindow = 1_200;
    private int accountRequestsPerWindow = 5_000;
    private int fallbackReadingsPerWindow = 5_000;
    private Duration fallbackReadingAge = Duration.ofMinutes(1);
    private int ipRequestsPerWindow = 1_000;
    private boolean backpressureEnabled = true;
    private Duration backpressureCooldown = Duration.ofSeconds(30);
    private int auditCapacity = 1_000;
    private boolean kafkaPublishEnabled = false;
    private Mqtt mqtt = new Mqtt();

    @Getter
    @Setter
    public static class Mqtt extends MqttBroker {

        private boolean enabled;
        private Map<String, MqttBroker> brokers = Map.of();
    }

    @Getter
    @Setter
    public static class MqttBroker {

        private UUID accountId;
        private Set<String> sourceIds = Set.of();
        private Path trustList;
        private Path clientCertificate;
        private Path privateKey;

        @Getter
        @Setter
        private String username;

        @Getter
        @Setter
        private String password;

        @Getter
        @Setter
        private Duration reconnectInterval = Duration.ofSeconds(5);

        @Getter
        @Setter
        private Duration connectionTimeout = Duration.ofSeconds(10);

        @Getter
        @Setter
        private String brokerUrl = "tcp://localhost:1883";

        @Getter
        @Setter
        private String clientId = "voltcanary-ingestion";

        @Getter
        @Setter
        private String topicFilter = "voltcanary/sources/+/telemetry";
    }
}
