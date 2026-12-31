package com.voltcanary.common.web;

import com.voltcanary.common.web.ConfigurableOwnerReads.Failure;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

final class ObservationOwnerClient extends OwnerRevisionClient {

    private static final OwnerResponsePolicy READINESS_RESPONSE = new OwnerResponsePolicy(
        OwnerReadFailureCode.CAPTURE_OWNER_UNAVAILABLE,
        Map.of()
    );

    private static final OwnerResponsePolicy EVIDENCE_RESPONSE = new OwnerResponsePolicy(
        OwnerReadFailureCode.CAPTURE_OWNER_UNAVAILABLE,
        Map.of(
            HttpStatus.CONFLICT,
            OwnerReadFailureCode.CAPTURE_READ_CONFLICT,
            HttpStatus.UNPROCESSABLE_ENTITY,
            OwnerReadFailureCode.SOURCE_CAPTURE_UNAVAILABLE
        )
    );

    ObservationOwnerClient(BoundedOwnerTransport transport) {
        super(transport);
    }

    public byte[] observationReadiness(String internalToken, byte[] schemaPin, long deadline) {
        return internalObservationRead(
            "/internal/observations/binding-readiness",
            internalToken,
            schemaPin,
            deadline,
            READINESS_RESPONSE
        );
    }

    public byte[] observations(String internalToken, byte[] request, long deadline) {
        return internalObservationRead(
            "/internal/observations/read",
            internalToken,
            request,
            deadline,
            EVIDENCE_RESPONSE
        );
    }

    public byte[] observationCoverage(
        String internalToken,
        UUID proof,
        byte[] request,
        long deadline
    ) {
        if (proof == null) {
            throw new Failure(OwnerReadFailureCode.OWNER_TARGET_INVALID);
        }
        return internalObservationRead(
            "/internal/observations/source-coverage/" + proof + "/read",
            internalToken,
            request,
            deadline,
            EVIDENCE_RESPONSE
        );
    }

    public byte[] observationCoverageSearch(String internalToken, byte[] request, long deadline) {
        return internalObservationRead(
            "/internal/observations/source-coverage/find",
            internalToken,
            request,
            deadline,
            EVIDENCE_RESPONSE
        );
    }

    private byte[] internalObservationRead(
        String path,
        String internalToken,
        byte[] schemaPin,
        long deadline,
        OwnerResponsePolicy responsePolicy
    ) {
        if (
            internalToken == null ||
            internalToken.isBlank() ||
            schemaPin == null ||
            schemaPin.length == 0 ||
            schemaPin.length > MAX_CONTROL_REQUEST_BYTES
        ) {
            throw new Failure(OwnerReadFailureCode.CAPTURE_OWNER_UNAVAILABLE);
        }
        if (System.nanoTime() - deadline >= 0) {
            throw new Failure(OwnerReadFailureCode.OWNER_SNAPSHOT_EXPIRED);
        }
        try {
            return transport.exchange(
                HttpMethod.POST,
                path,
                new Object[] {},
                INTERNAL_SERVICE_TOKEN_HEADER,
                internalToken,
                schemaPin,
                deadline,
                responsePolicy
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure(OwnerReadFailureCode.CAPTURE_OWNER_UNAVAILABLE);
        }
    }
}
