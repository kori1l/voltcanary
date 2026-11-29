package com.voltcanary.device.configurable.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.vcl.VclDocument;
import com.voltcanary.vcl.VclException;
import java.time.Instant;
import java.util.Set;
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
        require(
            Set.of("ATOMIC_INSERT", "ATOMIC_UPSERT", "STAGED_REPLACE", "CHUNKED_UPSERT").contains(
                spec.path("mode").asText()
            ),
            "UNSUPPORTED_IMPORT_MODE"
        );
        int rowLimit = spec.path("mode").asText().equals("CHUNKED_UPSERT") ? 10_000 : 500;
        require(
            spec.at("/limits/maxRows").longValue() <= rowLimit &&
                spec.at("/limits/maxBytes").longValue() <= 1_048_576,
            "LIMIT_EXCEEDED"
        );
    }

    public static void requireApplicable(JsonNode saved, Instant now, String scope) {
        require(saved.path("status").asText().equals("PREPARED"), "REVIEW_STATE_CONFLICT");
        require(now.isBefore(Instant.parse(saved.path("expires_at").asText())), "REVIEW_EXPIRED");
        require(scope.equals(saved.path("scope_digest").asText()), "ACCESS_SCOPE_CHANGED");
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
        if (!valid) throw new VclException(code, "");
    }
}
