package com.voltcanary.telemetry.config;

import jakarta.validation.constraints.Min;
import com.voltcanary.telemetry.variable.domain.VariablePendingPolicy;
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

    private boolean enabled;

    @Min(VariablePendingPolicy.MIN_CAPACITY)
    private int pendingEventCapacity = VariablePendingPolicy.DEFAULT_CAPACITY;

    private String deviceServiceBaseUrl = "http://localhost:8082";
    private String internalServiceToken = "dev-internal-token";
}
