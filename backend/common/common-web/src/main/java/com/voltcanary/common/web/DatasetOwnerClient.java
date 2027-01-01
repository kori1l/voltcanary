package com.voltcanary.common.web;

import com.voltcanary.common.security.VclWorkerAssertion;
import com.voltcanary.common.web.ConfigurableOwnerReads.Failure;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

final class DatasetOwnerClient extends OwnerRevisionClient {

    private static final OwnerResponsePolicy DATASET_READ_RESPONSE = new OwnerResponsePolicy(
        OwnerReadFailureCode.DATASET_OWNER_UNAVAILABLE,
        Map.of(
            HttpStatus.UNAUTHORIZED,
            OwnerReadFailureCode.OWNER_ACCESS_REVOKED,
            HttpStatus.FORBIDDEN,
            OwnerReadFailureCode.OWNER_ACCESS_REVOKED,
            HttpStatus.NOT_FOUND,
            OwnerReadFailureCode.DATASET_UNAVAILABLE,
            HttpStatus.GONE,
            OwnerReadFailureCode.SNAPSHOT_EXPIRED,
            HttpStatus.CONFLICT,
            OwnerReadFailureCode.METADATA_SNAPSHOT_CHANGED
        )
    );

    DatasetOwnerClient(BoundedOwnerTransport transport) {
        super(transport);
    }

    public byte[] dataset(String authorization, UUID id, long revision, long deadline) {
        return read(
            authorization,
            "/data/datasets/{id}?schemaRevision={revision}",
            id,
            revision,
            deadline,
            OwnerRevisionKind.DATASET
        );
    }

    public byte[] datasetAsOf(
        String authorization,
        UUID id,
        byte[] body,
        long deadline,
        boolean split
    ) {
        return datasetRead(
            authorization,
            id,
            body,
            deadline,
            split ? "/data/datasets/{id}/query-asof-split" : "/data/datasets/{id}/query-asof"
        );
    }

    public byte[] datasetAsOfManifest(String authorization, UUID id, byte[] body, long deadline) {
        return datasetRead(
            authorization,
            id,
            body,
            deadline,
            "/data/datasets/{id}/query-asof-manifest"
        );
    }

    private byte[] datasetRead(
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
            body.length > ConfigurableOwnerReads.MAX_READ_REQUEST_BYTES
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
                DATASET_READ_RESPONSE
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure(OwnerReadFailureCode.DATASET_OWNER_UNAVAILABLE);
        }
    }

    public byte[] workerDatasetDescription(
        String assertion,
        UUID id,
        long revision,
        long deadline
    ) {
        return workerRevision(
            assertion,
            id,
            revision,
            deadline,
            "/internal/vcl/datasets/{id}?schemaRevision={revision}",
            OwnerRevisionKind.DATASET
        );
    }

    public byte[] workerDatasetAsOfManifest(String assertion, UUID id, byte[] body, long deadline) {
        return workerDatasetRows(
            assertion,
            id,
            body,
            deadline,
            "/internal/vcl/datasets/{id}/query-asof-manifest"
        );
    }

    public byte[] workerDatasetAsOf(
        String assertion,
        UUID id,
        byte[] body,
        long deadline,
        boolean split
    ) {
        return workerDatasetRows(
            assertion,
            id,
            body,
            deadline,
            split
                ? "/internal/vcl/datasets/{id}/query-asof-split"
                : "/internal/vcl/datasets/{id}/query-asof"
        );
    }

    private byte[] workerDatasetRows(
        String assertion,
        UUID id,
        byte[] body,
        long deadline,
        String path
    ) {
        if (
            assertion == null ||
            assertion.isBlank() ||
            assertion.length() > VclWorkerAssertion.MAX_SERIALIZED_CHARACTERS ||
            id == null ||
            body == null ||
            body.length == 0 ||
            body.length > ConfigurableOwnerReads.MAX_READ_REQUEST_BYTES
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
                DATASET_READ_RESPONSE
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure(OwnerReadFailureCode.DATASET_OWNER_UNAVAILABLE);
        }
    }
}
