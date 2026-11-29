package com.voltcanary.device.configurable.port;

import com.voltcanary.device.configurable.domain.SourceMappingReceipt;
import com.voltcanary.vcl.VclSourceBindingDescription;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface SourceMappingReceipts {
    record Revision(
        long base,
        long applied,
        UUID snapshot,
        String definitionDigest,
        String reviewDigest,
        String conversion,
        String reviewScope
    ) {}

    record Source(String mappingJson, Instant updatedAt) {}

    Optional<Revision> latest(VclSourceBindingDescription source, UUID field);
    Optional<SourceMappingReceipt> find(VclSourceBindingDescription base, String digest);
    void lockAccount(UUID actor);
    void lockSource(UUID id, UUID account);
    Source source(UUID id);
    void updateAndPublish(UUID account, UUID id, String mapping, Instant updatedAt);
    void append(VclSourceBindingDescription base, SourceMappingReceipt result, String conversion);
}
