package com.voltcanary.common.web;

import static com.voltcanary.common.web.ConfigurableOwnerReads.MAX_BYTES;

import com.voltcanary.common.web.ConfigurableOwnerReads.Failure;
import java.util.UUID;

final class DatasetOwnerClient extends OwnerRevisionClient {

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
            "DATASET"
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
            !authorization.startsWith("Bearer ") ||
            authorization.substring(7).isBlank()
        ) {
            throw new Failure("OWNER_AUTHENTICATION_REQUIRED");
        }
        if (
            id == null || body == null || body.length == 0 || body.length > MAX_BYTES
        ) throw new Failure("OWNER_TARGET_INVALID");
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
                    if (status == 404) throw new Failure("DATASET_UNAVAILABLE");
                    if (status == 410) throw new Failure("SNAPSHOT_EXPIRED");
                    if (status == 409) throw new Failure("METADATA_SNAPSHOT_CHANGED");
                    if (status != 200) throw new Failure("DATASET_OWNER_UNAVAILABLE");
                }
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure("DATASET_OWNER_UNAVAILABLE");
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
            "DATASET"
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
            assertion.length() > 4096 ||
            id == null ||
            body == null ||
            body.length == 0 ||
            body.length > MAX_BYTES
        ) {
            throw new Failure("OWNER_AUTHENTICATION_REQUIRED");
        }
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
                    if (status == 404) throw new Failure("DATASET_UNAVAILABLE");
                    if (status == 410) throw new Failure("SNAPSHOT_EXPIRED");
                    if (status == 409) throw new Failure("METADATA_SNAPSHOT_CHANGED");
                    if (status != 200) throw new Failure("DATASET_OWNER_UNAVAILABLE");
                }
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure("DATASET_OWNER_UNAVAILABLE");
        }
    }
}
