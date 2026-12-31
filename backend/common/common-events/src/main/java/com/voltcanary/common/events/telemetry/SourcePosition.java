package com.voltcanary.common.events.telemetry;

import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/** Producer-declared position. It proves neither a complete feed nor event-time coverage. */
public record SourcePosition(UUID epoch, String sequence) {
    public static final int MAX_SEQUENCE_DIGITS = 18;
    private static final Pattern SEQUENCE_TEXT = Pattern.compile(
        "[1-9][0-9]{0," + (MAX_SEQUENCE_DIGITS - 1) + "}"
    );

    public static boolean validSequence(String value) {
        return value != null && SEQUENCE_TEXT.matcher(value).matches();
    }

    public SourcePosition {
        Objects.requireNonNull(epoch);
        if (!validSequence(sequence)) {
            throw new IllegalArgumentException("Invalid producer sequence");
        }
    }

    public long ordinal() {
        return Long.parseLong(sequence);
    }
}
