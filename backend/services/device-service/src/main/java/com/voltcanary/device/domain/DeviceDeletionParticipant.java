package com.voltcanary.device.domain;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

/** Services that must finish their own cleanup before the registry row is finalized. */
public enum DeviceDeletionParticipant {
    SIMULATOR("simulator"),
    HSL("hsl"),
    TELEMETRY("telemetry"),
    ANALYTICS("analytics"),
    ALERTS("alerts");

    private static final String STEP_SEPARATOR = ",";
    private final String wireName;

    DeviceDeletionParticipant(String wireName) {
        this.wireName = wireName;
    }

    public String wireName() {
        return wireName;
    }

    /** Reads persisted progress. Unknown steps are ignored: participants are idempotent and rerun. */
    public static Set<DeviceDeletionParticipant> parseSteps(String completedSteps) {
        var steps = EnumSet.noneOf(DeviceDeletionParticipant.class);
        var persisted = new HashSet<>(Arrays.asList(completedSteps.split(STEP_SEPARATOR)));
        for (var participant : values()) {
            if (persisted.contains(participant.wireName)) steps.add(participant);
        }
        return steps;
    }

    public static String formatSteps(Set<DeviceDeletionParticipant> steps) {
        return steps
            .stream()
            .map(DeviceDeletionParticipant::wireName)
            .collect(Collectors.joining(STEP_SEPARATOR));
    }
}
