package com.voltcanary.device.configurable.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.vcl.VclDocument;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclImportMode;
import java.time.Instant;
import java.util.UUID;

/** Pure import admission. Call against locked owner state before writing data or receipts. */
public final class NativeImportPolicy {

    private NativeImportPolicy() {}

    public static void validate(VclDocument document, UUID datasetId) {
        require(document.kind() == VclDocument.Kind.IMPORT, "IMPORT_REQUIRED");
        var spec = document.spec();
        require(
            spec.at("/target/datasetId").asText().equals(datasetId.toString()),
            "TARGET_CONFLICT"
        );
        VclImportMode mode = document.importMode();
        int rowLimit = NativeImportLimits.maxRows(mode);
        require(
            spec.at("/limits/maxRows").longValue() <= rowLimit &&
                spec.at("/limits/maxBytes").longValue() <= NativeImportLimits.MAX_SOURCE_BYTES,
            "LIMIT_EXCEEDED"
        );
    }

    public static void requireApplicable(NativeImportSaved saved, Instant now, String scope) {
        require(saved.status() == NativeImportReviewState.PREPARED, "REVIEW_STATE_CONFLICT");
        require(now.isBefore(saved.expiresAt()), "REVIEW_EXPIRED");
        require(scope.equals(saved.scopeDigest()), "ACCESS_SCOPE_CHANGED");
    }

    public static void requireCurrentTarget(NativeDataset dataset, JsonNode spec) {
        require(
            dataset
                .generation()
                .toString()
                .equals(spec.at("/targetPrecondition/generation").asText()) &&
                dataset.dataVersion() == spec.at("/targetPrecondition/dataVersion").longValue(),
            "VALIDATION_STALE"
        );
    }

    private static void require(boolean valid, String code) {
        if (!valid) {
            throw new VclException(code, "");
        }
    }
}
