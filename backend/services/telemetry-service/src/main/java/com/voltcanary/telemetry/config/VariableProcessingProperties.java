package com.voltcanary.telemetry.config;

import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

@Component
@ConfigurationProperties(prefix = "app.variables")
@Validated
@Getter
@Setter
public class VariableProcessingProperties {

    private static final int DEFAULT_PENDING_EVENT_CAPACITY = 10_000;
    private static final int MIN_PENDING_EVENT_CAPACITY = 1;

    private boolean enabled;

    @Min(MIN_PENDING_EVENT_CAPACITY)
    private int pendingEventCapacity = DEFAULT_PENDING_EVENT_CAPACITY;

    private String deviceServiceBaseUrl = "http://localhost:8082";
    private String internalServiceToken;
}
