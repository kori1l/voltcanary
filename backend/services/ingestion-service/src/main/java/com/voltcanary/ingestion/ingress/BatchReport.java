package com.voltcanary.ingestion.ingress;

import com.voltcanary.ingestion.dto.BatchIngestionItemResponse;
import com.voltcanary.ingestion.dto.IngestionAcceptedResponse;
import com.voltcanary.ingestion.pipeline.IngestionResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Collects the outcome of each reading of a batch in the order of the request. */
final class BatchReport {

    private enum Status {
        ACCEPTED,
        PARTIAL,
        REJECTED;

        String text() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private final List<BatchIngestionItemResponse> items = new ArrayList<>();
    private int accepted;
    private int duplicate;
    private int rejected;

    void ingested(IngestionResult result) {
        String reason = null;
        if (result.accepted()) {
            accepted++;
        } else {
            duplicate++;
            reason = result.message();
        }
        items.add(
            new BatchIngestionItemResponse(items.size(), result.message(), result.eventId(), reason)
        );
    }

    void rejected(String reason) {
        rejected++;
        items.add(
            new BatchIngestionItemResponse(items.size(), Status.REJECTED.text(), null, reason)
        );
    }

    IngestionAcceptedResponse response() {
        return IngestionAcceptedResponse.batch(
            status().text(),
            accepted,
            duplicate,
            rejected,
            List.copyOf(items)
        );
    }

    private Status status() {
        if (rejected == 0) {
            return Status.ACCEPTED;
        }
        return accepted == 0 && duplicate == 0 ? Status.REJECTED : Status.PARTIAL;
    }
}
