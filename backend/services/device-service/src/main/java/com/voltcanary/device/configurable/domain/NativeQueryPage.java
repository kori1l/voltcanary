package com.voltcanary.device.configurable.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.voltcanary.vcl.VclQueryCompleteness;
import com.voltcanary.vcl.VclQueryConsistency;
import com.voltcanary.vcl.VclQueryPageReason;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record NativeQueryPage(
    List<NativeRow> rows,
    String nextCursor,
    ReadManifest readManifest,
    VclQueryCompleteness completeness,
    VclQueryPageReason truncationReason
) {
    public record ReadManifest(
        UUID datasetId,
        long schemaRevision,
        UUID generation,
        long dataVersion,
        String schemaDigest,
        String accessScopeDigest,
        String queryDigest,
        VclQueryConsistency consistency,
        @JsonInclude(JsonInclude.Include.NON_NULL) UUID snapshotId
    ) {
        public ReadManifest {
            Objects.requireNonNull(consistency, "Read consistency is required");
            if ((consistency == VclQueryConsistency.SNAPSHOT) != (snapshotId != null)) {
                throw new IllegalArgumentException(
                    "Snapshot identity does not match read consistency"
                );
            }
        }
    }

    public NativeQueryPage {
        rows = List.copyOf(rows);
        Objects.requireNonNull(readManifest, "Read manifest is required");
        Objects.requireNonNull(completeness, "Query completeness is required");
        boolean valid = switch (completeness) {
            case PARTIAL -> nextCursor != null && truncationReason == VclQueryPageReason.PAGE_LIMIT;
            case UNKNOWN -> nextCursor == null &&
                truncationReason == VclQueryPageReason.LIVE_DATA_CHANGED &&
                readManifest.consistency() == VclQueryConsistency.LIVE;
            case COMPLETE -> nextCursor == null && truncationReason == null;
        };
        if (!valid) {
            throw new IllegalArgumentException("Query page metadata is inconsistent");
        }
    }
}
