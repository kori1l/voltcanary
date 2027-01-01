package com.voltcanary.ingestion.abuse;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.security.BoundedWindowRateLimiter;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.config.IngestionProperties;
import com.voltcanary.ingestion.failure.IngestionFailure;
import com.voltcanary.ingestion.source.ResolvedSource;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class IngestionRateLimiter {

    private static final int MAX_LOCAL_COUNTERS = 100_000;

    /** The counter and its expiry are set together: a key without expiry would never be removed. */
    private static final RedisScript<Long> COUNT_SCRIPT = new DefaultRedisScript<>(
        "local n=redis.call('INCR',KEYS[1]); if n==1 or redis.call('PTTL',KEYS[1])<0 then redis.call('PEXPIRE',KEYS[1],ARGV[1]); end; return n;",
        Long.class
    );

    private final IngestionProperties properties;
    private final BoundedWindowRateLimiter counters = new BoundedWindowRateLimiter(
        MAX_LOCAL_COUNTERS
    );
    private final StringRedisTemplate redisTemplate;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    public IngestionRateLimiter(
        IngestionProperties properties,
        Optional<StringRedisTemplate> redisTemplate,
        MeterRegistry meterRegistry,
        Clock clock
    ) {
        this.clock = clock;
        this.properties = properties;
        this.redisTemplate = redisTemplate.orElse(null);
        this.meterRegistry = meterRegistry;
    }

    public void check(IncomingTelemetryMessage message, ResolvedSource source) {
        if (!properties.isRateLimitEnabled()) {
            return;
        }
        check("source:" + source.externalId(), properties.getSourceRequestsPerWindow());
        check("device:" + source.deviceId(), properties.getDeviceRequestsPerWindow());
        checkAccount(source.accountId());
        if (message.clientIp() != null && !message.clientIp().isBlank()) {
            check("ip:" + message.clientIp(), properties.getIpRequestsPerWindow());
        }
    }

    /** Only live, authenticated sources may continue while commercial storage is unreachable. */
    public boolean continueLive(IncomingTelemetryMessage message, ResolvedSource source) {
        if (
            !properties.isRateLimitEnabled() ||
            !properties.isRedisRateLimitEnabled() ||
            redisTemplate == null ||
            message.historicalImport() ||
            message.sourceToken() == null ||
            message.sourceToken().isBlank() ||
            source.accountId() == null ||
            source.dataSourceId() == null ||
            message.occurredAt().isBefore(clock.instant().minus(properties.getFallbackReadingAge()))
        ) {
            return false;
        }
        return Boolean.TRUE.equals(
            allowRedis(
                "commercial-fallback",
                currentWindowStartedAt(),
                properties.getFallbackReadingsPerWindow()
            )
        );
    }

    private void checkAccount(UUID accountId) {
        if (accountId != null) {
            check("account:" + accountId, properties.getAccountRequestsPerWindow());
        }
    }

    private void check(String key, int limit) {
        long windowStartedAt = currentWindowStartedAt();
        if (properties.isRedisRateLimitEnabled() && redisTemplate != null) {
            Boolean allowed = allowRedis(key, windowStartedAt, limit);
            if (allowed != null) {
                if (!allowed) {
                    reject();
                }
                return;
            }
        }
        if (!allowInMemory(key, windowStartedAt, limit)) {
            reject();
        }
    }

    private Boolean allowRedis(String key, long windowStartedAt, int limit) {
        String redisKey = "ingestion:rate-limit:" + key + ":" + windowStartedAt;
        Timer.Sample sample = Timer.start(meterRegistry);
        String outcome = "allowed";
        try {
            Long count = redisTemplate.execute(
                COUNT_SCRIPT,
                List.of(redisKey),
                Long.toString(redisTtl().toMillis())
            );
            boolean allowed = count != null && count <= limit;
            outcome = allowed ? "allowed" : "limited";
            return allowed;
        } catch (RuntimeException exception) {
            outcome = "error";
            meterRegistry
                .counter(
                    "voltcanary.ingestion.redis.rate_limit.errors",
                    "reason",
                    exception.getClass().getSimpleName()
                )
                .increment();
            log.warn(
                "ingestionRateLimitRedisUnavailable reasonCode={}",
                exception.getClass().getSimpleName()
            );
            if (!properties.isLocalCorrectnessStateEnabled()) {
                throw new ApplicationFailure(
                    IngestionFailure.RATE_LIMIT_STORE_UNAVAILABLE,
                    "Shared ingestion rate limit store unavailable",
                    exception
                );
            }
            return null;
        } finally {
            sample.stop(
                meterRegistry.timer(
                    "voltcanary.ingestion.redis.rate_limit.latency",
                    "outcome",
                    outcome
                )
            );
        }
    }

    private boolean allowInMemory(String key, long windowStartedAt, int limit) {
        meterRegistry
            .counter(
                "voltcanary.ingestion.rate_limit.local_only",
                "mode",
                properties.isLocalCorrectnessStateEnabled() ? "explicit" : "implicit"
            )
            .increment();
        return counters.allow(key, windowStartedAt, limit);
    }

    private Duration redisTtl() {
        return properties.getRateLimitWindow().multipliedBy(2);
    }

    private void reject() {
        throw new ApplicationFailure(
            IngestionFailure.RATE_LIMIT_EXCEEDED,
            "Ingestion rate limit exceeded"
        );
    }

    private long currentWindowStartedAt() {
        long windowMillis = Math.max(1, properties.getRateLimitWindow().toMillis());
        long now = clock.millis();
        return now - (now % windowMillis);
    }
}
