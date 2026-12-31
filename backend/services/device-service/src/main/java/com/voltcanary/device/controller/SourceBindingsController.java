package com.voltcanary.device.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.events.JsonIntegerRange;
import com.voltcanary.device.configurable.application.NativeReviewRequests;
import com.voltcanary.device.configurable.application.SourceBindingDescriptions;
import com.voltcanary.device.configurable.application.SourceCaptureDescriptions;
import com.voltcanary.device.configurable.application.SourceMappingConfirmations;
import com.voltcanary.device.configurable.application.SourceMappingPreviews;
import com.voltcanary.device.configurable.application.SourceObservationReads;
import com.voltcanary.device.configurable.domain.SourceMappingReceipt;
import com.voltcanary.device.security.AuthenticatedUserResolver;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclObservationPage;
import com.voltcanary.vcl.VclObservationRead;
import com.voltcanary.vcl.VclObservationReadiness;
import com.voltcanary.vcl.VclSourceBindingDescription;
import com.voltcanary.vcl.VclSourceCaptureDescription;
import com.voltcanary.vcl.VclSourceCoverage;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class SourceBindingsController {

    private static final Pattern SHA256_DIGEST = Pattern.compile("[0-9a-f]{64}");

    private final SourceBindingDescriptions descriptions;
    private final AuthenticatedUserResolver users;
    private final SourceCaptureDescriptions captures;
    private final SourceObservationReads observations;
    private final SourceMappingPreviews mappings;
    private final SourceMappingConfirmations confirmations;

    @GetMapping("/data/source-bindings/{id}")
    public VclSourceBindingDescription describe(
        @RequestHeader HttpHeaders headers,
        @PathVariable UUID id,
        @RequestParam(required = false) Long schemaRevision
    ) {
        return descriptions.describe(users.resolve(headers), id, schemaRevision);
    }

    @GetMapping("/data/source-bindings/{id}/capture")
    public VclSourceCaptureDescription capture(
        @RequestHeader HttpHeaders headers,
        @PathVariable UUID id,
        @RequestParam long schemaRevision
    ) {
        return captures.describe(users.resolve(headers), id, schemaRevision);
    }

    @PostMapping("/data/source-bindings/{id}/observations")
    public VclObservationPage observations(
        @RequestHeader HttpHeaders headers,
        @PathVariable UUID id,
        @RequestBody byte[] body
    ) {
        var actor = users.resolve(headers);
        return observations.read(actor, id, VclObservationRead.parse(body));
    }

    @PostMapping("/data/source-bindings/{id}/coverage/{proof}")
    public VclSourceCoverage coverage(
        @RequestHeader HttpHeaders headers,
        @PathVariable UUID id,
        @PathVariable UUID proof,
        @RequestBody byte[] body
    ) {
        return observations.coverage(
            users.resolve(headers),
            id,
            VclObservationReadiness.parsePin(body),
            proof
        );
    }

    @PostMapping("/data/source-bindings/{id}/mapping-preview")
    public SourceMappingPreviews.Preview mappingPreview(
        @RequestHeader HttpHeaders headers,
        @PathVariable UUID id,
        @RequestBody byte[] body
    ) {
        var actor = users.resolve(headers);
        var request = NativeReviewRequests.closed(
            body,
            Set.of("schemaRevision", "fieldId", "conversion", "sample")
        );
        return mappings.preview(
            actor,
            id,
            mappingRevision(request),
            mappingField(request),
            request.path("conversion"),
            request.path("sample")
        );
    }

    @PostMapping("/data/source-bindings/{id}/mapping-confirmation")
    public SourceMappingReceipt mappingConfirmation(
        @RequestHeader HttpHeaders headers,
        @PathVariable UUID id,
        @RequestBody byte[] body
    ) {
        var actor = users.resolve(headers);
        var request = NativeReviewRequests.closed(
            body,
            Set.of("schemaRevision", "fieldId", "conversion", "mappingDigest")
        );
        var digest = request.path("mappingDigest").textValue();
        if (digest == null || !SHA256_DIGEST.matcher(digest).matches()) {
            throw new VclException("REVIEW_DIGEST_INVALID", "");
        }
        return confirmations.confirm(
            actor,
            id,
            mappingRevision(request),
            mappingField(request),
            request.path("conversion"),
            digest
        );
    }

    @GetMapping("/data/source-bindings/{id}/mapping-receipts/{digest}")
    public SourceMappingReceipt mappingReceipt(
        @RequestHeader HttpHeaders headers,
        @PathVariable UUID id,
        @PathVariable String digest,
        @RequestParam long schemaRevision
    ) {
        if (
            !SHA256_DIGEST.matcher(digest).matches() ||
            schemaRevision < 1 ||
            schemaRevision > JsonIntegerRange.MAX_SAFE_INTEGER
        ) {
            throw new VclException("REVIEW_DIGEST_INVALID", "");
        }
        return confirmations.receipt(users.resolve(headers), id, schemaRevision, digest);
    }

    @PostMapping("/data/source-bindings/{id}/mapping-replay")
    public SourceMappingPreviews.Replay mappingReplay(
        @RequestHeader HttpHeaders headers,
        @PathVariable UUID id,
        @RequestBody byte[] body
    ) {
        var actor = users.resolve(headers);
        var request = NativeReviewRequests.closed(
            body,
            Set.of("schemaRevision", "fieldId", "sample")
        );
        return mappings.replay(
            actor,
            id,
            mappingRevision(request),
            mappingField(request),
            request.path("sample")
        );
    }

    @PostMapping("/data/source-bindings/{id}/mapping-event-replay")
    public SourceMappingPreviews.EventReplay mappingEventReplay(
        @RequestHeader HttpHeaders headers,
        @PathVariable UUID id,
        @RequestBody byte[] body
    ) {
        var actor = users.resolve(headers);
        var request = NativeReviewRequests.closed(
            body,
            Set.of("schemaRevision", "schemaSnapshotId", "metrics")
        );
        UUID snapshot;
        try {
            String raw = request.path("schemaSnapshotId").asText();
            snapshot = UUID.fromString(raw);
            if (!snapshot.toString().equalsIgnoreCase(raw)) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException invalid) {
            throw new VclException("TARGET_INVALID", "/schemaSnapshotId");
        }
        return mappings.replayEvent(
            actor,
            id,
            mappingRevision(request),
            snapshot,
            request.path("metrics")
        );
    }

    private static long mappingRevision(JsonNode request) {
        var revision = request.path("schemaRevision");
        if (!revision.isIntegralNumber() || revision.longValue() < 1) {
            throw new VclException("BINDING_REVISION_INVALID", "");
        }
        return revision.longValue();
    }

    private static UUID mappingField(JsonNode request) {
        String field = request.path("fieldId").asText();
        UUID fieldId;
        try {
            fieldId = UUID.fromString(field);
            if (!fieldId.toString().equalsIgnoreCase(field)) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException invalid) {
            throw new VclException("FIELD_KEYS_INVALID", "");
        }
        return fieldId;
    }
}
