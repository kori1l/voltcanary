package com.voltcanary.telemetry.observation;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Explicit server opt-in and bounded first profile; no automatic capture of every source. */
@Component
@ConfigurationProperties(prefix = "app.observations")
@Getter
public class ObservationCaptureProperties {

    private static final int MAX_BINDINGS = 64;
    private static final int MIN_PENDING_LIMIT = 1;
    private static final int MAX_PENDING_LIMIT = 10_000;
    private static final long MIN_OBSERVATION_LIMIT = 1;
    private static final long MAX_OBSERVATION_LIMIT = 1_000_000;
    private static final long DEFAULT_OBSERVATION_LIMIT = 100_000;
    private static final String SCHEMA_GROUP_PREFIX = "observation-schemas-";

    @Setter
    private boolean enabled;

    private Set<UUID> bindingIds = Set.of();
    private int pendingLimit = MAX_PENDING_LIMIT;
    private long observationLimit = DEFAULT_OBSERVATION_LIMIT;

    public void setBindingIds(Set<UUID> value) {
        if (value == null || value.size() > MAX_BINDINGS) {
            throw new IllegalArgumentException("Invalid observation binding limit");
        }
        bindingIds = Set.copyOf(value);
    }

    public void setPendingLimit(int value) {
        if (value < MIN_PENDING_LIMIT || value > MAX_PENDING_LIMIT) {
            throw new IllegalArgumentException("Invalid pending limit");
        }
        pendingLimit = value;
    }

    public void setObservationLimit(long value) {
        if (value < MIN_OBSERVATION_LIMIT || value > MAX_OBSERVATION_LIMIT) {
            throw new IllegalArgumentException("Invalid observation limit");
        }
        observationLimit = value;
    }

    public boolean captures(UUID id) {
        return enabled && bindingIds.contains(id);
    }

    public String schemaGroup() {
        String selection = bindingIds
            .stream()
            .map(UUID::toString)
            .sorted()
            .collect(Collectors.joining(","));
        return (
            SCHEMA_GROUP_PREFIX + UUID.nameUUIDFromBytes(selection.getBytes(StandardCharsets.UTF_8))
        );
    }
}
