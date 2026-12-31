package com.voltcanary.device.configurable.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.device.configurable.port.SourceBindingCatalog;
import com.voltcanary.device.configurable.port.SourceMappingReceipts;
import com.voltcanary.vcl.VclBooleanTokens;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclParser;
import com.voltcanary.vcl.VclSourceBindingDescription;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
final class SourceMappingHistory {

    private static final VclParser PARSER = new VclParser();
    private final SourceBindingCatalog bindings;
    private final SourceMappingReceipts receipts;

    SourceMappingHistory(SourceBindingCatalog bindings, SourceMappingReceipts receipts) {
        this.bindings = bindings;
        this.receipts = receipts;
    }

    Optional<JsonNode> conversion(VclSourceBindingDescription source, UUID field) {
        var latest = receipts.latest(source, field);
        if (latest.isEmpty()) {
            return Optional.empty();
        }
        var revision = latest.orElseThrow();
        var applied = bindings.describe(source.actorId(), source.id(), revision.applied());
        if (
            !revision.snapshot().equals(applied.snapshotId()) ||
            !revision.definitionDigest().equals(applied.definitionDigest())
        ) {
            throw new VclException("MAPPING_RECEIPT_INTEGRITY", "");
        }
        var conversion = PARSER.readJson(revision.conversion().getBytes(StandardCharsets.UTF_8));
        var base = bindings.describe(source.actorId(), source.id(), revision.base());
        String scope =
            revision.reviewScope() == null ? source.accessScopeDigest() : revision.reviewScope();
        if (
            !VclCanonical.encode(conversion).equals(revision.conversion()) ||
            !SourceMappingPreviews.digest(base.definitionDigest(), scope, field, conversion).equals(
                revision.reviewDigest()
            )
        ) {
            throw new VclException("MAPPING_RECEIPT_INTEGRITY", "");
        }
        VclBooleanTokens.parse(conversion, "/conversion");
        return Optional.of(conversion);
    }
}
