package com.voltcanary.device.domain;

import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/** Services that remove their own device data before the registry removes the device. */
public enum DeviceDeletionParticipant {
    SIMULATOR,
    HSL,
    TELEMETRY,
    ANALYTICS,
    ALERTS;

    private static final String SEPARATOR = ",";

    public String storedName() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Unknown steps are ignored: participants are idempotent, and one bad row must not stop the queue. */
    public static Set<DeviceDeletionParticipant> parse(String storedNames) {
        var parsed = EnumSet.noneOf(DeviceDeletionParticipant.class);
        if (storedNames == null) {
            return parsed;
        }
        var stored = Arrays.stream(storedNames.split(SEPARATOR))
            .map(String::strip)
            .collect(Collectors.toSet());
        Arrays.stream(values())
            .filter(participant -> stored.contains(participant.storedName()))
            .forEach(parsed::add);
        return parsed;
    }

    public static String format(Collection<DeviceDeletionParticipant> participants) {
        return participants
            .stream()
            .map(DeviceDeletionParticipant::storedName)
            .collect(Collectors.joining(SEPARATOR));
    }
}
