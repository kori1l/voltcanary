package com.voltcanary.ingestion.pipeline;

import java.util.Locale;
import java.util.UUID;

public record IngestionResult(Outcome outcome, UUID eventId) {

    public enum Outcome {
        ACCEPTED,
        FILTERED,
        DUPLICATE
    }

    public boolean accepted() {
        return outcome != Outcome.DUPLICATE;
    }

    public String message() {
        return outcome.name().toLowerCase(Locale.ROOT);
    }
}
