package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.vcl.VclCoverageSearch;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclObservationPage;
import java.time.Instant;
import java.util.function.Consumer;

/** Reads the rows of a half-open time range from one journal within a byte budget. */
final class JournalRangeReader {

    private static final int PAGE_SIZE = 128;

    private JournalRangeReader() {}

    static void read(
        SourceCaptureSnapshot journal,
        Instant from,
        Instant until,
        long byteBudget,
        Consumer<JsonNode> row
    ) {
        long remaining = byteBudget;
        for (var start = from; start.isBefore(until); ) {
            var end = start.plus(VclCoverageSearch.MAX_INTERVAL);
            if (end.isAfter(until)) {
                end = until;
            }
            String after = journal.generationStartCheckpoint();
            VclObservationPage page;
            do {
                page = journal.readPage(after, PAGE_SIZE, start, end);
                remaining -= page.bytes().length;
                if (remaining < 0) {
                    throw new VclException("WINDOW_INPUT_BYTE_BUDGET_EXCEEDED", "");
                }
                page.observations().forEach(row);
                after = page.nextCheckpoint();
            } while (page.hasMore());
            start = end;
        }
    }
}
