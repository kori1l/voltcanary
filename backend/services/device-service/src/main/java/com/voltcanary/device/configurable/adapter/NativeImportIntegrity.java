package com.voltcanary.device.configurable.adapter;

import com.voltcanary.device.configurable.domain.NativeImportReviewState;
import com.voltcanary.device.configurable.domain.NativeImportSaved;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import java.time.Instant;
import java.util.UUID;

/** Rebind the stored review to its exact document/plan, actor, scope and original expiry. */
final class NativeImportIntegrity {

    private static final String REVIEW_DIGEST_PREFIX = "NATIVE_IMPORT/2:";

    /** Everything of an import that the user confirms with the review digest. */
    record Reviewed(
        String documentDigest,
        String scopeDigest,
        String planDigest,
        Instant expiresAt,
        int totalRows,
        int validRows,
        String errorsJson
    ) {}

    private NativeImportIntegrity() {}

    static String digest(UUID id, UUID account, UUID actor, Reviewed reviewed) {
        return VclCanonical.sha256(
            REVIEW_DIGEST_PREFIX +
                id +
                ":" +
                account +
                ":" +
                actor +
                ":" +
                reviewed.documentDigest() +
                ":" +
                reviewed.scopeDigest() +
                ":" +
                reviewed.planDigest() +
                ":" +
                reviewed.expiresAt() +
                ":" +
                reviewed.totalRows() +
                ":" +
                reviewed.validRows() +
                ":" +
                VclCanonical.sha256(reviewed.errorsJson())
        );
    }

    static void verify(UUID id, UUID account, UUID actor, NativeImportSaved saved) {
        String expected = digest(
            id,
            account,
            actor,
            new Reviewed(
                saved.documentDigest(),
                saved.scopeDigest(),
                saved.planDigest(),
                saved.expiresAt(),
                saved.totalRows(),
                saved.validRows(),
                saved.errorsJson()
            )
        );
        if (
            !expected.equals(saved.reviewDigest()) ||
            !VclCanonical.sha256(saved.canonicalDocument()).equals(saved.documentDigest()) ||
            !VclCanonical.sha256(saved.canonicalPlan()).equals(saved.planDigest())
        ) {
            throw new VclException("IMPORT_INTEGRITY", "");
        }
        if (
            saved.status() != NativeImportReviewState.REJECTED &&
            saved.validRows() != saved.totalRows()
        ) {
            throw new VclException("IMPORT_INTEGRITY", "");
        }
    }
}
