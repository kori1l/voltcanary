package com.voltcanary.common.web;

import static com.voltcanary.common.web.ConfigurableOwnerReads.MAX_BYTES;

import com.voltcanary.common.web.ConfigurableOwnerReads.Failure;
import java.util.UUID;

final class SourceCaptureOwnerClient extends OwnerRevisionClient {

    SourceCaptureOwnerClient(BoundedOwnerTransport transport) {
        super(transport);
    }

    public byte[] sourceBinding(String authorization, UUID id, long revision, long deadline) {
        return read(
            authorization,
            "/data/source-bindings/{id}?schemaRevision={revision}",
            id,
            revision,
            deadline,
            "SOURCE_BINDING"
        );
    }

    public byte[] sourceCapture(String authorization, UUID id, long revision, long deadline) {
        return read(
            authorization,
            "/data/source-bindings/{id}/capture?schemaRevision={revision}",
            id,
            revision,
            deadline,
            "SOURCE_CAPTURE"
        );
    }

    public byte[] workerSourceCapture(String assertion, UUID id, long revision, long deadline) {
        if (
            assertion == null ||
            assertion.isBlank() ||
            assertion.length() > 4096 ||
            id == null ||
            revision < 1
        ) {
            throw new Failure("OWNER_AUTHENTICATION_REQUIRED");
        }
        if (System.nanoTime() - deadline >= 0) throw new Failure("OWNER_SNAPSHOT_EXPIRED");
        try {
            return transport.exchange(
                org.springframework.http.HttpMethod.GET,
                "/internal/vcl/source-bindings/{id}/capture?schemaRevision={revision}",
                new Object[] { id, revision },
                "X-VCL-Worker-Assertion",
                assertion,
                null,
                deadline,
                status -> {
                    if (status == 401 || status == 403) throw new Failure("OWNER_ACCESS_REVOKED");
                    if (status == 404) throw new Failure("SOURCE_BINDING_UNAVAILABLE");
                    if (status == 409) throw new Failure("METADATA_SNAPSHOT_CHANGED");
                    if (status != 200) throw new Failure("SOURCE_CAPTURE_OWNER_UNAVAILABLE");
                }
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure("SOURCE_CAPTURE_OWNER_UNAVAILABLE");
        }
    }

    public byte[] workerSourceObservations(String assertion, UUID id, byte[] body, long deadline) {
        return workerSourcePost(
            assertion,
            id,
            "/internal/vcl/source-bindings/{id}/observations",
            body,
            deadline
        );
    }

    public byte[] workerSourceCoverage(
        String assertion,
        UUID id,
        UUID proof,
        byte[] body,
        long deadline
    ) {
        if (proof == null) throw new Failure("OWNER_TARGET_INVALID");
        return workerSourcePost(
            assertion,
            id,
            "/internal/vcl/source-bindings/{id}/coverage/" + proof,
            body,
            deadline
        );
    }

    public byte[] workerSourceCoverageSearch(
        String assertion,
        UUID id,
        byte[] body,
        long deadline
    ) {
        return workerSourcePost(
            assertion,
            id,
            "/internal/vcl/source-bindings/{id}/coverage-search",
            body,
            deadline
        );
    }

    private byte[] workerSourcePost(
        String assertion,
        UUID id,
        String path,
        byte[] body,
        long deadline
    ) {
        if (
            assertion == null ||
            assertion.isBlank() ||
            assertion.length() > 4096 ||
            id == null ||
            body == null ||
            body.length == 0 ||
            body.length > 8192
        ) throw new Failure("OWNER_AUTHENTICATION_REQUIRED");
        if (System.nanoTime() - deadline >= 0) throw new Failure("OWNER_SNAPSHOT_EXPIRED");
        try {
            return transport.exchange(
                org.springframework.http.HttpMethod.POST,
                path,
                new Object[] { id },
                "X-VCL-Worker-Assertion",
                assertion,
                body,
                deadline,
                status -> {
                    if (status == 401 || status == 403) throw new Failure("OWNER_ACCESS_REVOKED");
                    if (status == 404) throw new Failure("SOURCE_BINDING_UNAVAILABLE");
                    if (status == 409) throw new Failure("METADATA_SNAPSHOT_CHANGED");
                    if (status == 422) throw new Failure("SOURCE_CAPTURE_UNAVAILABLE");
                    if (status != 200) throw new Failure("SOURCE_CAPTURE_OWNER_UNAVAILABLE");
                }
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure("SOURCE_CAPTURE_OWNER_UNAVAILABLE");
        }
    }

    public byte[] sourceObservations(String authorization, UUID id, byte[] body, long deadline) {
        return sourceObservationRead(
            authorization,
            id,
            body,
            deadline,
            "/data/source-bindings/{id}/observations"
        );
    }

    public byte[] sourceCoverage(
        String authorization,
        UUID id,
        UUID proof,
        byte[] body,
        long deadline
    ) {
        if (proof == null) throw new Failure("OWNER_TARGET_INVALID");
        return sourceObservationRead(
            authorization,
            id,
            body,
            deadline,
            "/data/source-bindings/{id}/coverage/" + proof
        );
    }

    private byte[] sourceObservationRead(
        String authorization,
        UUID id,
        byte[] body,
        long deadline,
        String path
    ) {
        if (
            authorization == null ||
            !authorization.startsWith("Bearer ") ||
            authorization.substring(7).isBlank()
        ) throw new Failure("OWNER_AUTHENTICATION_REQUIRED");
        if (id == null || body == null || body.length == 0 || body.length > 8192) throw new Failure(
            "OWNER_TARGET_INVALID"
        );
        if (System.nanoTime() - deadline >= 0) throw new Failure("OWNER_SNAPSHOT_EXPIRED");
        try {
            return transport.exchange(
                org.springframework.http.HttpMethod.POST,
                path,
                new Object[] { id },
                "Authorization",
                authorization,
                body,
                deadline,
                status -> {
                    if (status == 401 || status == 403) throw new Failure("OWNER_ACCESS_REVOKED");
                    if (status == 404) throw new Failure("SOURCE_BINDING_UNAVAILABLE");
                    if (status == 409) throw new Failure("METADATA_SNAPSHOT_CHANGED");
                    if (status == 422) throw new Failure("SOURCE_CAPTURE_UNAVAILABLE");
                    if (status != 200) throw new Failure("SOURCE_CAPTURE_OWNER_UNAVAILABLE");
                }
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure("SOURCE_CAPTURE_OWNER_UNAVAILABLE");
        }
    }
}
