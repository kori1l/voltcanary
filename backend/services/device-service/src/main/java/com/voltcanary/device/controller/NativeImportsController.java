package com.voltcanary.device.controller;

import com.voltcanary.device.configurable.application.NativeImportWorkflows;
import com.voltcanary.device.configurable.domain.NativeImport;
import com.voltcanary.device.configurable.domain.NativeImportLimits;
import com.voltcanary.device.configurable.domain.NativeImportStatus;
import com.voltcanary.device.configurable.port.NativeImports;
import com.voltcanary.device.security.AuthenticatedUserResolver;
import com.voltcanary.vcl.VclImportFormat;
import com.voltcanary.vcl.VclImportMode;
import com.voltcanary.vcl.VclImportProfile;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/data")
@RequiredArgsConstructor
public class NativeImportsController {

    private final AuthenticatedUserResolver users;
    private final NativeImportWorkflows imports;

    @PostMapping(value = "/import-artifacts", consumes = "application/octet-stream")
    public NativeImports.Artifact upload(
        @RequestHeader HttpHeaders headers,
        @RequestHeader("Idempotency-Key") String key,
        jakarta.servlet.http.HttpServletRequest request
    ) throws java.io.IOException {
        var actor = users.resolve(headers);
        // Bound the read before allocating or decoding an attacker-controlled body.
        return imports.upload(
            actor,
            key,
            request.getInputStream().readNBytes(NativeImportLimits.MAX_SOURCE_BYTES + 1)
        );
    }

    @PostMapping("/datasets/{dataset}/import-reviews")
    public NativeImport validate(
        @RequestHeader HttpHeaders headers,
        @PathVariable UUID dataset,
        @RequestBody byte[] body
    ) {
        return imports.validate(users.resolve(headers), dataset, body);
    }

    @GetMapping("/datasets/{dataset}/import-reviews/{id}")
    public NativeImport inspect(
        @RequestHeader HttpHeaders headers,
        @PathVariable UUID dataset,
        @PathVariable UUID id
    ) {
        return imports.inspect(users.resolve(headers), dataset, id);
    }

    @PostMapping("/datasets/{dataset}/import-reviews/{id}/apply")
    public org.springframework.http.ResponseEntity<NativeImport> apply(
        @RequestHeader HttpHeaders headers,
        @PathVariable UUID dataset,
        @PathVariable UUID id,
        @RequestBody byte[] body
    ) {
        var result = imports.apply(users.resolve(headers), dataset, id, body);
        return org.springframework.http.ResponseEntity.status(
            result.status() == NativeImportStatus.RUNNING ? HttpStatus.ACCEPTED : HttpStatus.OK
        ).body(result);
    }

    @GetMapping("/jobs/{id}")
    public NativeImport inspectJob(@RequestHeader HttpHeaders headers, @PathVariable UUID id) {
        return imports.inspectJob(users.resolve(headers), id);
    }

    @PostMapping("/jobs/{id}/advance")
    public NativeImport advance(
        @RequestHeader HttpHeaders headers,
        @PathVariable UUID id,
        @RequestBody byte[] body
    ) {
        return imports.advance(users.resolve(headers), id, body);
    }

    @PostMapping("/jobs/{id}/cancel")
    public NativeImport cancel(
        @RequestHeader HttpHeaders headers,
        @PathVariable UUID id,
        @RequestBody(required = false) byte[] body
    ) {
        return imports.cancel(users.resolve(headers), id, body);
    }

    @GetMapping("/jobs/{id}/chunks")
    public com.fasterxml.jackson.databind.JsonNode chunks(
        @RequestHeader HttpHeaders headers,
        @PathVariable UUID id,
        @org.springframework.web.bind.annotation.RequestParam(
            defaultValue = "" + NativeImportLimits.BEFORE_FIRST_CHUNK
        ) int afterChunk,
        @org.springframework.web.bind.annotation.RequestParam(
            defaultValue = "" + NativeImportLimits.MAX_CHUNK_PAGE_SIZE
        ) int limit
    ) {
        return imports.chunks(users.resolve(headers), id, afterChunk, limit);
    }

    @GetMapping("/import-capabilities")
    public java.util.Map<String, Object> capabilities(@RequestHeader HttpHeaders headers) {
        users.resolve(headers);
        return java.util.Map.of(
            "profile",
            "native-import-2",
            "modes",
            java.util.List.of(VclImportMode.values()),
            "formats",
            java.util.List.of(VclImportFormat.values()),
            "maxSourceBytes",
            NativeImportLimits.MAX_SOURCE_BYTES,
            "maxPlanBytes",
            NativeImportLimits.MAX_PLAN_BYTES,
            "maxAtomicRows",
            VclImportProfile.MAX_ATOMIC_ROWS,
            "maxReplacementRows",
            NativeImportLimits.MAX_REPLACEMENT_ROWS,
            "maxChunkedRows",
            NativeImportLimits.MAX_CHUNKED_ROWS,
            "chunkRows",
            NativeImportLimits.CHUNK_ROWS,
            "references",
            java.util.Map.of(
                "maxOwners",
                NativeImportLimits.MAX_REFERENCE_OWNERS,
                "maxKeys",
                NativeImportLimits.MAX_REFERENCE_KEYS,
                "cardinality",
                "EXACT_ONE",
                "owner",
                "NATIVE"
            )
        );
    }
}
