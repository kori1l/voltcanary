package com.voltcanary.aiagent.settings;

import java.time.Duration;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.ai.tasks")
@Getter
public class AiTaskProperties {

    public static final Duration MAX_EXPIRY = Duration.ofHours(24);
    public static final Duration MIN_RETENTION = Duration.ofDays(30);

    private Duration expiry = MAX_EXPIRY;

    @Setter
    private Duration retention = MIN_RETENTION;

    public void setExpiry(Duration expiry) {
        if (
            expiry == null ||
            expiry.isZero() ||
            expiry.isNegative() ||
            expiry.compareTo(MAX_EXPIRY) > 0
        ) {
            throw new IllegalArgumentException(
                "AI task retry window must be positive and at most 24 hours"
            );
        }
        this.expiry = expiry;
    }
}
