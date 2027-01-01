package com.voltcanary.device.configurable.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.device.configurable.domain.NativeImportProgress;
import com.voltcanary.device.configurable.domain.NativeImportProgressState;
import com.voltcanary.device.configurable.domain.NativeImportReviewState;
import com.voltcanary.device.configurable.domain.NativeImportSaved;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NativeImportStorageContractTest {

    private static final UUID JOB = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ACCOUNT = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID ACTOR = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final Instant EXPIRES = Instant.parse("2026-12-04T00:00:00Z");
    private static final String SCOPE = "a".repeat(64);
    private static final int REVIEWED_ROWS = 2;

    @Test
    void immutableSnapshotKeepsReviewHashAndActorBinding() {
        String document = "{}",
            plan = "[]",
            errors = "[]";
        String digest = NativeImportIntegrity.digest(
            JOB,
            ACCOUNT,
            ACTOR,
            new NativeImportIntegrity.Reviewed(
                VclCanonical.sha256(document),
                SCOPE,
                VclCanonical.sha256(plan),
                EXPIRES,
                REVIEWED_ROWS,
                REVIEWED_ROWS,
                errors
            )
        );
        assertEquals("f087da36b38503958ff3a4316f5157ad76ceaa6fc58b96bb56095f19938dc4a8", digest);
        var saved = new NativeImportSaved(
            "key",
            SCOPE,
            VclCanonical.sha256(document),
            document,
            digest,
            plan,
            VclCanonical.sha256(plan),
            NativeImportReviewState.PREPARED,
            errors,
            null,
            EXPIRES,
            REVIEWED_ROWS,
            REVIEWED_ROWS
        );
        NativeImportIntegrity.verify(JOB, ACCOUNT, ACTOR, saved);
        assertThrows(VclException.class, () ->
            NativeImportIntegrity.verify(JOB, ACCOUNT, JOB, saved)
        );
        var changed = new NativeImportSaved(
            saved.idempotencyKey(),
            saved.scopeDigest(),
            saved.documentDigest(),
            saved.canonicalDocument(),
            saved.reviewDigest(),
            "[ ]",
            saved.planDigest(),
            saved.status(),
            saved.errorsJson(),
            saved.resultJson(),
            saved.expiresAt(),
            saved.totalRows(),
            saved.validRows()
        );
        assertThrows(VclException.class, () ->
            NativeImportIntegrity.verify(JOB, ACCOUNT, ACTOR, changed)
        );
    }

    @Test
    void actualProgressCodecRetainsNullOutcomeAndRejectsReviewStates() throws Exception {
        var mapper = new ObjectMapper().setSerializationInclusion(JsonInclude.Include.NON_NULL);
        var progress = new NativeImportProgress(
            JOB,
            NativeImportProgressState.RUNNING,
            1,
            0,
            100,
            ACCOUNT,
            4,
            null
        );
        var json = mapper.valueToTree(progress);
        assertEquals("RUNNING", json.path("status").textValue());
        assertTrue(json.has("outcomeCode") && json.path("outcomeCode").isNull());
        assertEquals(progress, mapper.treeToValue(json, NativeImportProgress.class));
        for (String invalid : List.of("\"PREPARED\"", "\"EXPIRED\"", "0", "true", "null")) {
            var malformed = json.deepCopy();
            ((com.fasterxml.jackson.databind.node.ObjectNode) malformed).set(
                "status",
                mapper.readTree(invalid)
            );
            assertThrows(JsonMappingException.class, () ->
                mapper.treeToValue(malformed, NativeImportProgress.class)
            );
        }
        assertEquals(
            "IMPORT_INTEGRITY",
            assertThrows(VclException.class, () ->
                NativeImportReviewState.fromStored("RUNNING")
            ).code()
        );
        assertEquals(
            "IMPORT_INTEGRITY",
            assertThrows(VclException.class, () ->
                NativeImportProgressState.fromStored("PREPARED")
            ).code()
        );
    }
}
