package com.voltcanary.aiagent.nativeops;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Scope;
import com.voltcanary.common.events.JsonIntegerRange;
import com.voltcanary.vcl.VclBooleanTokens;
import com.voltcanary.vcl.VclCanonical;
import java.util.Objects;
import java.util.UUID;

/** Immutable parameters shared by confirmed dispatch and receipt inspection. */
record ReviewedSourceMapping(
    UUID bindingId,
    long schemaRevision,
    UUID fieldId,
    JsonNode conversion,
    String digest
) {
    private static final long MIN_SCHEMA_REVISION = 1L;

    ReviewedSourceMapping {
        Objects.requireNonNull(bindingId);
        Objects.requireNonNull(fieldId);
        if (
            schemaRevision < MIN_SCHEMA_REVISION ||
            schemaRevision > JsonIntegerRange.MAX_SAFE_INTEGER ||
            !VclCanonical.isSha256Digest(digest)
        ) {
            throw new IllegalArgumentException("NATIVE_MAPPING_REVIEW_CHANGED");
        }
        conversion = conversion.deepCopy();
        VclBooleanTokens.parse(conversion, "/conversion");
    }

    @Override
    public JsonNode conversion() {
        return conversion.deepCopy();
    }

    JsonNode confirm(NativeOwnerClient owner, String authorization, Scope scope) {
        return owner.confirmMapping(
            authorization,
            scope,
            bindingId,
            schemaRevision,
            fieldId,
            conversion(),
            digest
        );
    }

    JsonNode inspect(NativeOwnerClient owner, String authorization, Scope scope) {
        return owner.inspectMapping(
            authorization,
            scope,
            bindingId,
            schemaRevision,
            fieldId,
            digest
        );
    }
}
