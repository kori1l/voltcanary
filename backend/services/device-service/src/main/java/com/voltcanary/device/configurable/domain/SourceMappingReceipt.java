package com.voltcanary.device.configurable.domain;

import java.util.UUID;

public record SourceMappingReceipt(
    UUID bindingId,
    UUID deviceId,
    UUID fieldId,
    String mappingDigest,
    long schemaRevision,
    UUID schemaSnapshotId,
    String definitionDigest
) {}
