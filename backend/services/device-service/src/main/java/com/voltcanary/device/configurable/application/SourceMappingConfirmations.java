package com.voltcanary.device.configurable.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.events.telemetry.TelemetryFieldType;
import com.voltcanary.device.configurable.domain.SourceMappingReceipt;
import com.voltcanary.device.configurable.port.SourceBindingCatalog;
import com.voltcanary.device.configurable.port.SourceMappingReceipts;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.variable.application.VariableRetentionGuard;
import com.voltcanary.vcl.VclBooleanTokens;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclSourceBindingDescription;
import com.voltcanary.vcl.VclSourceMappingReview;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Confirms an exact preview under the source lock and publishes its immutable schema revision. */
@Service
@RequiredArgsConstructor
public class SourceMappingConfirmations {

    private final SourceBindingCatalog bindings;
    private final SourceMappingReceipts receipts;
    private final ObjectMapper mapper;
    private final VariableRetentionGuard retention;
    private final SourceMappingHistory history;
    private final Clock clock;

    @Transactional(readOnly = true)
    public SourceMappingReceipt receipt(
        AuthenticatedUser actor,
        UUID id,
        long revision,
        String digest
    ) {
        var base = bindings.describe(actor.id(), id, revision);
        var receipt = findReceipt(base, digest);
        if (receipt == null) {
            throw new VclException("MAPPING_RECEIPT_UNAVAILABLE", "");
        }
        return receipt;
    }

    private SourceMappingReceipt findReceipt(VclSourceBindingDescription base, String digest) {
        return receipts.find(base, digest).orElse(null);
    }

    @Transactional
    public SourceMappingReceipt confirm(
        AuthenticatedUser actor,
        UUID id,
        long revision,
        UUID fieldId,
        JsonNode conversion,
        String digest
    ) {
        VclBooleanTokens.parse(conversion, "/conversion");
        receipts.lockAccount(actor.id());
        var initial = bindings.describe(actor.id(), id, revision);
        receipts.lockSource(id, initial.accountId());
        var base = bindings.describe(actor.id(), id, revision);
        if (!base.sourceActive()) {
            throw new VclException("SOURCE_NOT_ACTIVE", "");
        }
        if (!SourceMappingPreviews.digest(base, fieldId, conversion).equals(digest)) {
            throw new VclException("MAPPING_REVIEW_CONFLICT", "");
        }
        var existing = findReceipt(base, digest);
        if (existing != null) {
            return existing;
        }
        if (base.currentSchemaRevision() != revision) {
            throw new VclException("BINDING_REVISION_CHANGED", "");
        }
        String key = fieldKey(base.definition(), fieldId);
        var source = receipts.source(id);
        var mapping = mapping(source);
        applyConversion(mapping, key, history.conversion(base, fieldId), conversion);
        retention.check(
            id,
            mapper.convertValue(mapping, new TypeReference<Map<String, Object>>() {})
        );
        Instant now = clock.instant();
        Instant after = source.updatedAt().plus(ChronoUnit.MICROS.getDuration());
        receipts.updateAndPublish(
            base.accountId(),
            id,
            mapping.toString(),
            now.isAfter(after) ? now : after
        );
        var applied = bindings.describe(actor.id(), id, null);
        var result = new SourceMappingReceipt(
            id,
            applied.deviceId(),
            fieldId,
            digest,
            applied.schemaRevision(),
            applied.snapshotId(),
            applied.definitionDigest()
        );
        receipts.append(base, result, VclCanonical.encode(conversion));
        return result;
    }

    private ObjectNode mapping(SourceMappingReceipts.Source source) {
        try {
            return (ObjectNode) mapper.readTree(source.mappingJson());
        } catch (IOException | ClassCastException failure) {
            throw new VclException("BINDING_CONFIGURATION_INVALID", "");
        }
    }

    /** Turns the stored field into a boolean one; a field reviewed before must match its receipt. */
    private static void applyConversion(
        ObjectNode mapping,
        String key,
        Optional<JsonNode> previous,
        JsonNode conversion
    ) {
        boolean changed = false;
        for (var field : mapping.at("/telemetryPolicy/fields")) {
            if (!key.equals(field.path("key").textValue())) {
                continue;
            }
            String type = field.path("type").textValue();
            if (previous.isPresent()) {
                if (
                    !TelemetryFieldType.BOOLEAN.wireValue().equals(type) ||
                    !previous
                        .get()
                        .equals(
                            mapping.path(VclSourceMappingReview.REVIEWED_BOOLEAN_MAPPINGS).path(key)
                        )
                ) {
                    throw new VclException("MAPPING_RECEIPT_INTEGRITY", "");
                }
                if (previous.get().equals(conversion)) {
                    throw new VclException("MAPPING_UNCHANGED", "");
                }
            } else if (!TelemetryFieldType.STRING.wireValue().equals(type)) {
                throw new VclException("CONVERSION_TYPE_MISMATCH", "");
            }
            ((ObjectNode) field).put("type", TelemetryFieldType.BOOLEAN.wireValue());
            changed = true;
        }
        if (!changed) {
            throw new VclException("MAPPING_FIELD_UNAVAILABLE", "");
        }
        mapping
            .withObjectProperty(VclSourceMappingReview.REVIEWED_BOOLEAN_MAPPINGS)
            .set(key, conversion.deepCopy());
    }

    private static String fieldKey(JsonNode definition, UUID id) {
        for (var mapping : definition.path("fieldMappings")) {
            if (
                id.toString().equals(mapping.path("fieldId").textValue()) &&
                mapping.path("vclReady").booleanValue()
            ) {
                return mapping.path("sourceKey").textValue();
            }
        }
        throw new VclException("MAPPING_FIELD_UNAVAILABLE", "");
    }
}
