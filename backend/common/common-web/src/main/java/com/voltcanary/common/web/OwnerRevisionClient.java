package com.voltcanary.common.web;

import static com.voltcanary.common.web.ConfigurableOwnerReads.MAX_BYTES;

import com.voltcanary.common.web.ConfigurableOwnerReads.Failure;
import java.util.UUID;

/** Shared revision-read protocol; route selection belongs to concrete owner clients. */
abstract class OwnerRevisionClient {

    protected final BoundedOwnerTransport transport;

    OwnerRevisionClient(BoundedOwnerTransport transport) {
        this.transport = transport;
    }

    protected byte[] workerRevision(
        String assertion,
        UUID id,
        long revision,
        long deadline,
        String path,
        String kind
    ) {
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
                path,
                new Object[] { id, revision },
                "X-VCL-Worker-Assertion",
                assertion,
                null,
                deadline,
                status -> {
                    if (status == 401 || status == 403) throw new Failure("OWNER_ACCESS_REVOKED");
                    if (status == 404) throw new Failure(kind + "_UNAVAILABLE");
                    if (status == 409) throw new Failure("METADATA_SNAPSHOT_CHANGED");
                    if (status != 200) throw new Failure(kind + "_OWNER_UNAVAILABLE");
                }
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure(kind + "_OWNER_UNAVAILABLE");
        }
    }

    protected byte[] read(
        String authorization,
        String route,
        UUID id,
        long revision,
        long deadline,
        String kind
    ) {
        if (
            authorization == null ||
            !authorization.startsWith("Bearer ") ||
            authorization.substring(7).isBlank()
        ) {
            throw new Failure("OWNER_AUTHENTICATION_REQUIRED");
        }
        if (id == null || revision < 1) throw new Failure("OWNER_TARGET_INVALID");
        if (System.nanoTime() - deadline >= 0) throw new Failure("OWNER_SNAPSHOT_EXPIRED");
        try {
            return transport.exchange(
                org.springframework.http.HttpMethod.GET,
                route,
                new Object[] { id, revision },
                "Authorization",
                authorization,
                null,
                deadline,
                status -> {
                    if (status == 401 || status == 403) throw new Failure("OWNER_ACCESS_REVOKED");
                    if (status == 404) throw new Failure(kind + "_UNAVAILABLE");
                    if (status == 409 && kind.equals("SOURCE_CAPTURE")) throw new Failure(
                        "METADATA_SNAPSHOT_CHANGED"
                    );
                    if (status != 200) throw new Failure(kind + "_OWNER_UNAVAILABLE");
                }
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure(kind + "_OWNER_UNAVAILABLE");
        }
    }
}
