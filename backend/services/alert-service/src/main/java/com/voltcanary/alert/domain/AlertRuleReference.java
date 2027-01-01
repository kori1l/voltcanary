package com.voltcanary.alert.domain;

import java.util.Optional;
import java.util.UUID;

/** Analytics emits a UUID for stored rules and a catalog name for built-in detectors. */
public final class AlertRuleReference {

    private AlertRuleReference() {}

    public static Optional<UUID> storedId(String reference) {
        if (reference == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(reference));
        } catch (IllegalArgumentException catalogName) {
            return Optional.empty();
        }
    }
}
