package com.voltcanary.alert.config;

import java.time.Duration;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.alert.escalation")
@Getter
public class AlertEscalationProperties {

    private static final Duration DEFAULT_WARNING_DELAY = Duration.ofMinutes(30);
    private static final Duration DEFAULT_HIGH_DELAY = Duration.ofMinutes(15);
    private static final Duration DEFAULT_CRITICAL_DELAY = Duration.ofMinutes(5);

    @Setter
    private boolean enabled = true;

    private Duration warningAfter = DEFAULT_WARNING_DELAY;
    private Duration highAfter = DEFAULT_HIGH_DELAY;
    private Duration criticalAfter = DEFAULT_CRITICAL_DELAY;

    public void setWarningAfter(Duration warningAfter) {
        this.warningAfter = positiveOrDefault(warningAfter, DEFAULT_WARNING_DELAY);
    }

    public void setHighAfter(Duration highAfter) {
        this.highAfter = positiveOrDefault(highAfter, DEFAULT_HIGH_DELAY);
    }

    public void setCriticalAfter(Duration criticalAfter) {
        this.criticalAfter = positiveOrDefault(criticalAfter, DEFAULT_CRITICAL_DELAY);
    }

    private Duration positiveOrDefault(Duration value, Duration defaultValue) {
        if (value == null || value.isNegative() || value.isZero()) {
            return defaultValue;
        }
        return value;
    }
}
