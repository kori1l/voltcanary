package com.voltcanary.device.configurable.port;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.device.configurable.domain.NativeQueryPage;
import com.voltcanary.device.configurable.domain.NativeRow;
import com.voltcanary.vcl.VclAsOfReason;
import com.voltcanary.vcl.VclAsOfStatus;
import com.voltcanary.vcl.VclDocument;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface NativeRowQueries {
    record Snapshot(UUID snapshotId, Instant expiresAt, int rowCount) {}

    record AsOf(
        VclAsOfStatus status,
        VclAsOfReason reason,
        NativeRow row,
        NativeQueryPage.ReadManifest readManifest
    ) {
        public AsOf {
            requireOutcome(status, reason, row);
        }
    }

    record AsOfSegment(
        @com.fasterxml.jackson.annotation.JsonFormat(
            shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING
        )
        Instant start,
        @com.fasterxml.jackson.annotation.JsonFormat(
            shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING
        )
        Instant end,
        VclAsOfStatus status,
        VclAsOfReason reason,
        NativeRow row
    ) {
        public AsOfSegment {
            requireOutcome(status, reason, row);
        }
    }

    private static void requireOutcome(VclAsOfStatus status, VclAsOfReason reason, NativeRow row) {
        java.util.Objects.requireNonNull(status, "As-of status is required");
        boolean valid = switch (status) {
            case KNOWN -> reason == null && row != null;
            case UNKNOWN -> reason != null && row == null;
        };
        if (!valid) throw new IllegalArgumentException("As-of outcome is inconsistent");
    }

    record AsOfSplit(List<AsOfSegment> segments, NativeQueryPage.ReadManifest readManifest) {
        public AsOfSplit {
            segments = List.copyOf(segments);
        }
    }

    record AsOfProjection(UUID intervalFieldId, List<UUID> keyFieldIds) {
        public AsOfProjection {
            keyFieldIds = List.copyOf(keyFieldIds);
        }
    }

    /** Published profile of the supported queries. */
    JsonNode profile();
    NativeQueryPage query(UUID account, UUID actor, VclDocument document);
    Snapshot seal(UUID account, UUID actor, VclDocument document);
    Snapshot seal(UUID account, UUID actor, VclDocument document, AsOfProjection projection);
    AsOf asOf(
        UUID account,
        UUID actor,
        VclDocument document,
        UUID effectiveIntervalField,
        Instant eventTime,
        Map<UUID, JsonNode> keys
    );
    AsOfSplit splitAsOf(
        UUID account,
        UUID actor,
        VclDocument document,
        UUID effectiveIntervalField,
        Instant start,
        Instant end,
        Map<UUID, JsonNode> keys
    );
    NativeQueryPage.ReadManifest inspectAsOf(
        UUID account,
        UUID actor,
        VclDocument document,
        AsOfProjection projection
    );
}
