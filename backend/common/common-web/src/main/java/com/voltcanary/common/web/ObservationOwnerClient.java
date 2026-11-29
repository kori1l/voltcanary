package com.voltcanary.common.web;

import static com.voltcanary.common.web.ConfigurableOwnerReads.MAX_BYTES;

import com.voltcanary.common.web.ConfigurableOwnerReads.Failure;
import java.util.UUID;

final class ObservationOwnerClient extends OwnerRevisionClient {

    ObservationOwnerClient(BoundedOwnerTransport transport) {
        super(transport);
    }

    public byte[] observationReadiness(String internalToken, byte[] schemaPin, long deadline) {
        return internalObservationRead(
            "/internal/observations/binding-readiness",
            internalToken,
            schemaPin,
            deadline,
            false
        );
    }

    public byte[] observations(String internalToken, byte[] request, long deadline) {
        return internalObservationRead(
            "/internal/observations/read",
            internalToken,
            request,
            deadline,
            true
        );
    }

    public byte[] observationCoverage(
        String internalToken,
        UUID proof,
        byte[] request,
        long deadline
    ) {
        if (proof == null) throw new Failure("OWNER_TARGET_INVALID");
        return internalObservationRead(
            "/internal/observations/source-coverage/" + proof + "/read",
            internalToken,
            request,
            deadline,
            true
        );
    }

    public byte[] observationCoverageSearch(String internalToken, byte[] request, long deadline) {
        return internalObservationRead(
            "/internal/observations/source-coverage/find",
            internalToken,
            request,
            deadline,
            true
        );
    }

    private byte[] internalObservationRead(
        String path,
        String internalToken,
        byte[] schemaPin,
        long deadline,
        boolean page
    ) {
        if (
            internalToken == null ||
            internalToken.isBlank() ||
            schemaPin == null ||
            schemaPin.length == 0 ||
            schemaPin.length > 8192
        ) {
            throw new Failure("CAPTURE_OWNER_UNAVAILABLE");
        }
        if (System.nanoTime() - deadline >= 0) throw new Failure("OWNER_SNAPSHOT_EXPIRED");
        try {
            return transport.exchange(
                org.springframework.http.HttpMethod.POST,
                path,
                new Object[] {},
                "X-Internal-Service-Token",
                internalToken,
                schemaPin,
                deadline,
                status -> {
                    if (page && status == 409) throw new Failure("CAPTURE_READ_CONFLICT");
                    if (page && status == 422) throw new Failure("SOURCE_CAPTURE_UNAVAILABLE");
                    if (status != 200) throw new Failure("CAPTURE_OWNER_UNAVAILABLE");
                }
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure("CAPTURE_OWNER_UNAVAILABLE");
        }
    }
}
