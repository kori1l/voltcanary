package com.voltcanary.common.web;

import com.voltcanary.common.security.VclWorkerAssertion;
import com.voltcanary.common.web.ConfigurableOwnerReads.Failure;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

final class SourceCaptureOwnerClient extends OwnerRevisionClient {

    private static final OwnerResponsePolicy WORKER_SOURCE_CAPTURE_RESPONSE =
        new OwnerResponsePolicy(
            OwnerReadFailureCode.SOURCE_CAPTURE_OWNER_UNAVAILABLE,
            Map.of(
                HttpStatus.UNAUTHORIZED,
                OwnerReadFailureCode.OWNER_ACCESS_REVOKED,
                HttpStatus.FORBIDDEN,
                OwnerReadFailureCode.OWNER_ACCESS_REVOKED,
                HttpStatus.NOT_FOUND,
                OwnerReadFailureCode.SOURCE_BINDING_UNAVAILABLE,
                HttpStatus.CONFLICT,
                OwnerReadFailureCode.METADATA_SNAPSHOT_CHANGED
            )
        );

    private static final OwnerResponsePolicy WORKER_SOURCE_POST_RESPONSE = new OwnerResponsePolicy(
        OwnerReadFailureCode.SOURCE_CAPTURE_OWNER_UNAVAILABLE,
        Map.of(
            HttpStatus.UNAUTHORIZED,
            OwnerReadFailureCode.OWNER_ACCESS_REVOKED,
            HttpStatus.FORBIDDEN,
            OwnerReadFailureCode.OWNER_ACCESS_REVOKED,
            HttpStatus.NOT_FOUND,
            OwnerReadFailureCode.SOURCE_BINDING_UNAVAILABLE,
            HttpStatus.CONFLICT,
            OwnerReadFailureCode.METADATA_SNAPSHOT_CHANGED,
            HttpStatus.UNPROCESSABLE_ENTITY,
            OwnerReadFailureCode.SOURCE_CAPTURE_UNAVAILABLE
        )
    );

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
            OwnerRevisionKind.SOURCE_BINDING
        );
    }

    public byte[] sourceCapture(String authorization, UUID id, long revision, long deadline) {
        return read(
            authorization,
            "/data/source-bindings/{id}/capture?schemaRevision={revision}",
            id,
            revision,
            deadline,
            OwnerRevisionKind.SOURCE_CAPTURE
        );
    }

    public byte[] workerSourceCapture(String assertion, UUID id, long revision, long deadline) {
        if (
            assertion == null ||
            assertion.isBlank() ||
            assertion.length() > VclWorkerAssertion.MAX_SERIALIZED_CHARACTERS ||
            id == null ||
            revision < MIN_REVISION
        ) {
            throw new Failure(OwnerReadFailureCode.OWNER_AUTHENTICATION_REQUIRED);
        }
        if (System.nanoTime() - deadline >= 0) {
            throw new Failure(OwnerReadFailureCode.OWNER_SNAPSHOT_EXPIRED);
        }
        try {
            return transport.exchange(
                HttpMethod.GET,
                "/internal/vcl/source-bindings/{id}/capture?schemaRevision={revision}",
                new Object[] { id, revision },
                VclWorkerAssertion.HEADER,
                assertion,
                null,
                deadline,
                WORKER_SOURCE_CAPTURE_RESPONSE
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure(OwnerReadFailureCode.SOURCE_CAPTURE_OWNER_UNAVAILABLE);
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
        if (proof == null) {
            throw new Failure(OwnerReadFailureCode.OWNER_TARGET_INVALID);
        }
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
            assertion.length() > VclWorkerAssertion.MAX_SERIALIZED_CHARACTERS ||
            id == null ||
            body == null ||
            body.length == 0 ||
            body.length > MAX_CONTROL_REQUEST_BYTES
        ) {
            throw new Failure(OwnerReadFailureCode.OWNER_AUTHENTICATION_REQUIRED);
        }
        if (System.nanoTime() - deadline >= 0) {
            throw new Failure(OwnerReadFailureCode.OWNER_SNAPSHOT_EXPIRED);
        }
        try {
            return transport.exchange(
                HttpMethod.POST,
                path,
                new Object[] { id },
                VclWorkerAssertion.HEADER,
                assertion,
                body,
                deadline,
                WORKER_SOURCE_POST_RESPONSE
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure(OwnerReadFailureCode.SOURCE_CAPTURE_OWNER_UNAVAILABLE);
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
        if (proof == null) {
            throw new Failure(OwnerReadFailureCode.OWNER_TARGET_INVALID);
        }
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
            !authorization.startsWith(BEARER_PREFIX) ||
            authorization.substring(BEARER_PREFIX.length()).isBlank()
        ) {
            throw new Failure(OwnerReadFailureCode.OWNER_AUTHENTICATION_REQUIRED);
        }
        if (
            id == null ||
            body == null ||
            body.length == 0 ||
            body.length > MAX_CONTROL_REQUEST_BYTES
        ) {
            throw new Failure(OwnerReadFailureCode.OWNER_TARGET_INVALID);
        }
        if (System.nanoTime() - deadline >= 0) {
            throw new Failure(OwnerReadFailureCode.OWNER_SNAPSHOT_EXPIRED);
        }
        try {
            return transport.exchange(
                HttpMethod.POST,
                path,
                new Object[] { id },
                HttpHeaders.AUTHORIZATION,
                authorization,
                body,
                deadline,
                WORKER_SOURCE_POST_RESPONSE
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure(OwnerReadFailureCode.SOURCE_CAPTURE_OWNER_UNAVAILABLE);
        }
    }
}
