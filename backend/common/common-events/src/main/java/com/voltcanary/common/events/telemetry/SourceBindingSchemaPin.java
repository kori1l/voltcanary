package com.voltcanary.common.events.telemetry;

import com.voltcanary.common.events.JsonIntegerRange;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/** Server-resolved schema identity only; not authority, input generation or coverage/readiness. */
public record SourceBindingSchemaPin(
    UUID bindingId,
    UUID accountId,
    UUID deviceId,
    String externalSourceId,
    long schemaRevision,
    UUID snapshotId,
    String definitionDigest
) {
    public static final int MAX_EXTERNAL_SOURCE_ID_LENGTH = 512;
    public static final int MIN_SCHEMA_REVISION = 1;
    private static final int DIGEST_HEX_LENGTH = 64;
    private static final Pattern DEFINITION_DIGEST = Pattern.compile(
        "[0-9a-f]{" + DIGEST_HEX_LENGTH + "}"
    );

    public SourceBindingSchemaPin {
        Objects.requireNonNull(bindingId);
        Objects.requireNonNull(accountId);
        Objects.requireNonNull(deviceId);
        Objects.requireNonNull(snapshotId);
        if (
            externalSourceId == null ||
            externalSourceId.isBlank() ||
            externalSourceId.length() > MAX_EXTERNAL_SOURCE_ID_LENGTH ||
            schemaRevision < MIN_SCHEMA_REVISION ||
            schemaRevision > JsonIntegerRange.MAX_SAFE_INTEGER ||
            definitionDigest == null ||
            !DEFINITION_DIGEST.matcher(definitionDigest).matches()
        ) {
            throw new IllegalArgumentException("Invalid binding schema pin");
        }
    }

    @Override
    public String toString() {
        return (
            "SourceBindingSchemaPin[bindingId=" +
            bindingId +
            ", schemaRevision=" +
            schemaRevision +
            "]"
        );
    }
}
