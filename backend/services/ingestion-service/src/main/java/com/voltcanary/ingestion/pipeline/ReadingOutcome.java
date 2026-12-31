package com.voltcanary.ingestion.pipeline;

import java.util.Locale;

/** How the pipeline ended for one reading, as counted and audited. */
enum ReadingOutcome {
    ACCEPTED,
    DUPLICATE,
    FILTERED,
    FAILED_PUBLISH,
    REJECTED;

    static ReadingOutcome of(IngestionResult.Outcome result) {
        return switch (result) {
            case ACCEPTED -> ACCEPTED;
            case DUPLICATE -> DUPLICATE;
            case FILTERED -> FILTERED;
        };
    }

    String tag() {
        return name().toLowerCase(Locale.ROOT);
    }
}
