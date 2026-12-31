package com.voltcanary.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.ingestion.abuse.IngestionRateLimiter;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.canonical.IngestionContext;
import com.voltcanary.ingestion.canonical.TelemetryOrigin;
import com.voltcanary.ingestion.config.IngestionProperties;
import com.voltcanary.ingestion.failure.IngestionFailure;
import com.voltcanary.ingestion.source.ResolvedSource;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

class IngestionRedisOutageTest {

    @Test
    void rateLimiterFailsClosedWhenRedisIsUnavailableInMultiReplicaMode() {
        IngestionProperties properties = new IngestionProperties();
        properties.setRateLimitEnabled(true);
        properties.setRedisRateLimitEnabled(true);
        properties.setRateLimitWindow(Duration.ofMinutes(1));
        properties.setSourceRequestsPerWindow(1);
        properties.setDeviceRequestsPerWindow(10);
        properties.setAccountRequestsPerWindow(10);
        properties.setIpRequestsPerWindow(10);
        StringRedisTemplate redisTemplate = redisTemplateFailingOnIncrement();
        IngestionRateLimiter limiter = new IngestionRateLimiter(
            properties,
            Optional.of(redisTemplate),
            new SimpleMeterRegistry(),
            Clock.systemUTC()
        );
        ResolvedSource source = source();
        IncomingTelemetryMessage message = message(source.deviceId(), source.externalId());

        assertThatThrownBy(() -> limiter.check(message, source))
            .isInstanceOfSatisfying(ApplicationFailure.class, failure ->
                assertThat(failure.code()).isEqualTo(IngestionFailure.RATE_LIMIT_STORE_UNAVAILABLE)
            )
            .hasMessageContaining("Shared ingestion rate limit store unavailable");
    }

    @Test
    void rateLimiterUsesInMemoryCountersOnlyWhenLocalCorrectnessStateIsExplicit() {
        IngestionProperties properties = new IngestionProperties();
        properties.setRateLimitEnabled(true);
        properties.setRedisRateLimitEnabled(true);
        properties.setMultiReplicaMode(false);
        properties.setLocalCorrectnessStateEnabled(true);
        properties.setRateLimitWindow(Duration.ofMinutes(1));
        properties.setSourceRequestsPerWindow(1);
        properties.setDeviceRequestsPerWindow(10);
        properties.setAccountRequestsPerWindow(10);
        properties.setIpRequestsPerWindow(10);
        StringRedisTemplate redisTemplate = redisTemplateFailingOnIncrement();
        IngestionRateLimiter limiter = new IngestionRateLimiter(
            properties,
            Optional.of(redisTemplate),
            new SimpleMeterRegistry(),
            Clock.systemUTC()
        );
        ResolvedSource source = source();
        IncomingTelemetryMessage message = message(source.deviceId(), source.externalId());

        limiter.check(message, source);

        assertThatThrownBy(() -> limiter.check(message, source)).isInstanceOfSatisfying(
            ApplicationFailure.class,
            failure -> assertThat(failure.code()).isEqualTo(IngestionFailure.RATE_LIMIT_EXCEEDED)
        );
    }

    private StringRedisTemplate redisTemplateFailingOnIncrement() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        when(
            redisTemplate.execute(
                ArgumentMatchers.<RedisScript<Long>>any(),
                anyList(),
                any(Object[].class)
            )
        ).thenThrow(new RedisConnectionFailureException("redis unavailable"));
        return redisTemplate;
    }

    private IncomingTelemetryMessage message(UUID deviceId, String sourceId) {
        return new IncomingTelemetryMessage(
            sourceId,
            deviceId,
            null,
            Instant.now(),
            Instant.now(),
            Map.of("activePowerW", 840.2),
            TelemetryOrigin.httpPush(),
            new IngestionContext("correlation-1", "token", "127.0.0.1", Map.of()),
            false
        );
    }

    private ResolvedSource source() {
        return new ResolvedSource(
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            "plug-001",
            "SIMULATOR",
            "REST",
            SourceStatus.ACTIVE
        );
    }
}
