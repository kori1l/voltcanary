package com.voltcanary.common.web;

import com.voltcanary.common.security.VclWorkerAssertion;
import com.voltcanary.common.web.ConfigurableOwnerReads.Failure;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;

/** Shared revision-read protocol; route selection belongs to concrete owner clients. */
abstract class OwnerRevisionClient {

    protected static final String BEARER_PREFIX = "Bearer ";
    protected static final String INTERNAL_SERVICE_TOKEN_HEADER = "X-Internal-Service-Token";
    protected static final long MIN_REVISION = 1;
    protected static final long MIN_GRANT_EPOCH = 1;
    protected static final long UNVERSIONED_READ_REVISION = 1;
    protected static final int MAX_CONTROL_REQUEST_BYTES = 8192;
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
        OwnerRevisionKind kind
    ) {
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
                path,
                new Object[] { id, revision },
                VclWorkerAssertion.HEADER,
                assertion,
                null,
                deadline,
                kind.workerResponse
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure(kind.ownerUnavailable);
        }
    }

    protected byte[] read(
        String authorization,
        String route,
        UUID id,
        long revision,
        long deadline,
        OwnerRevisionKind kind
    ) {
        if (
            authorization == null ||
            !authorization.startsWith(BEARER_PREFIX) ||
            authorization.substring(BEARER_PREFIX.length()).isBlank()
        ) {
            throw new Failure(OwnerReadFailureCode.OWNER_AUTHENTICATION_REQUIRED);
        }
        if (id == null || revision < MIN_REVISION) {
            throw new Failure(OwnerReadFailureCode.OWNER_TARGET_INVALID);
        }
        if (System.nanoTime() - deadline >= 0) {
            throw new Failure(OwnerReadFailureCode.OWNER_SNAPSHOT_EXPIRED);
        }
        try {
            return transport.exchange(
                HttpMethod.GET,
                route,
                new Object[] { id, revision },
                HttpHeaders.AUTHORIZATION,
                authorization,
                null,
                deadline,
                kind.userResponse
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure(kind.ownerUnavailable);
        }
    }
}
