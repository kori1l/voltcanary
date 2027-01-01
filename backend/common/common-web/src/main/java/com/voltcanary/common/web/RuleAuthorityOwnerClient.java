package com.voltcanary.common.web;

import com.voltcanary.common.security.VclWorkerAssertion;
import com.voltcanary.common.web.ConfigurableOwnerReads.Failure;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

final class RuleAuthorityOwnerClient extends OwnerRevisionClient {

    private static final long EVIDENCE_POLICY_REVISION = 1;

    private enum WindowAlertRoute {
        EFFECT(""),
        RECEIPT("/receipt"),
        SETTLEMENT("/settlement");

        private final String suffix;

        WindowAlertRoute(String suffix) {
            this.suffix = suffix;
        }
    }

    private static final OwnerResponsePolicy WORKER_GRANT_DESCRIPTION_RESPONSE =
        new OwnerResponsePolicy(
            OwnerReadFailureCode.GRANT_OWNER_UNAVAILABLE,
            Map.of(
                HttpStatus.UNAUTHORIZED,
                OwnerReadFailureCode.OWNER_ACCESS_REVOKED,
                HttpStatus.FORBIDDEN,
                OwnerReadFailureCode.OWNER_ACCESS_REVOKED,
                HttpStatus.NOT_FOUND,
                OwnerReadFailureCode.AUTOMATION_GRANT_UNAVAILABLE,
                HttpStatus.CONFLICT,
                OwnerReadFailureCode.AUTOMATION_GRANT_INACTIVE
            )
        );

    private static final OwnerResponsePolicy WORKER_EVIDENCE_POLICY_RESPONSE =
        new OwnerResponsePolicy(
            OwnerReadFailureCode.POLICY_OWNER_UNAVAILABLE,
            Map.of(
                HttpStatus.UNAUTHORIZED,
                OwnerReadFailureCode.OWNER_ACCESS_REVOKED,
                HttpStatus.FORBIDDEN,
                OwnerReadFailureCode.OWNER_ACCESS_REVOKED,
                HttpStatus.NOT_FOUND,
                OwnerReadFailureCode.EVIDENCE_POLICY_UNAVAILABLE,
                HttpStatus.CONFLICT,
                OwnerReadFailureCode.EVIDENCE_POLICY_INACTIVE
            )
        );

    private static final OwnerResponsePolicy WORKER_WINDOW_ALERT_RESPONSE = new OwnerResponsePolicy(
        OwnerReadFailureCode.ALERT_EFFECT_OWNER_UNAVAILABLE,
        Map.of(
            HttpStatus.UNAUTHORIZED,
            OwnerReadFailureCode.OWNER_ACCESS_REVOKED,
            HttpStatus.FORBIDDEN,
            OwnerReadFailureCode.OWNER_ACCESS_REVOKED,
            HttpStatus.CONFLICT,
            OwnerReadFailureCode.ALERT_EFFECT_REFUSED,
            HttpStatus.NOT_FOUND,
            OwnerReadFailureCode.ALERT_EFFECT_RECEIPT_UNAVAILABLE
        )
    );

    RuleAuthorityOwnerClient(BoundedOwnerTransport transport) {
        super(transport);
    }

    public byte[] workerGrantDescription(String assertion, UUID id, long epoch, long deadline) {
        if (
            assertion == null ||
            assertion.isBlank() ||
            assertion.length() > VclWorkerAssertion.MAX_SERIALIZED_CHARACTERS ||
            id == null ||
            epoch < MIN_GRANT_EPOCH
        ) {
            throw new Failure(OwnerReadFailureCode.OWNER_AUTHENTICATION_REQUIRED);
        }
        if (System.nanoTime() - deadline >= 0) {
            throw new Failure(OwnerReadFailureCode.OWNER_SNAPSHOT_EXPIRED);
        }
        try {
            return transport.exchange(
                HttpMethod.GET,
                "/internal/vcl/grants/{id}?grantEpoch={epoch}",
                new Object[] { id, epoch },
                VclWorkerAssertion.HEADER,
                assertion,
                null,
                deadline,
                WORKER_GRANT_DESCRIPTION_RESPONSE
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure(OwnerReadFailureCode.GRANT_OWNER_UNAVAILABLE);
        }
    }

    public byte[] workerEvidencePolicy(String assertion, UUID id, long deadline) {
        if (
            assertion == null ||
            assertion.isBlank() ||
            assertion.length() > VclWorkerAssertion.MAX_SERIALIZED_CHARACTERS ||
            id == null
        ) {
            throw new Failure(OwnerReadFailureCode.OWNER_AUTHENTICATION_REQUIRED);
        }
        if (System.nanoTime() - deadline >= 0) {
            throw new Failure(OwnerReadFailureCode.OWNER_SNAPSHOT_EXPIRED);
        }
        try {
            return transport.exchange(
                HttpMethod.GET,
                "/internal/vcl/evidence-policies/{id}?revision={revision}",
                new Object[] { id, EVIDENCE_POLICY_REVISION },
                VclWorkerAssertion.HEADER,
                assertion,
                null,
                deadline,
                WORKER_EVIDENCE_POLICY_RESPONSE
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure(OwnerReadFailureCode.POLICY_OWNER_UNAVAILABLE);
        }
    }

    public byte[] workerWindowAlertEffect(String assertion, UUID id, byte[] body, long deadline) {
        return workerWindowAlert(assertion, id, body, deadline, WindowAlertRoute.EFFECT);
    }

    public byte[] workerWindowAlertReceipt(String assertion, UUID id, byte[] body, long deadline) {
        return workerWindowAlert(assertion, id, body, deadline, WindowAlertRoute.RECEIPT);
    }

    public byte[] workerWindowAlertSettlement(
        String assertion,
        UUID id,
        byte[] body,
        long deadline
    ) {
        return workerWindowAlert(assertion, id, body, deadline, WindowAlertRoute.SETTLEMENT);
    }

    private byte[] workerWindowAlert(
        String assertion,
        UUID id,
        byte[] body,
        long deadline,
        WindowAlertRoute route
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
                "/internal/vcl/window-alert-proposals/{id}" + route.suffix,
                new Object[] { id },
                VclWorkerAssertion.HEADER,
                assertion,
                body,
                deadline,
                WORKER_WINDOW_ALERT_RESPONSE
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure(OwnerReadFailureCode.ALERT_EFFECT_OWNER_UNAVAILABLE);
        }
    }

    public byte[] automationGrant(String authorization, UUID id, long deadline) {
        return read(
            authorization,
            "/alert-rules/configurable/grants/{id}",
            id,
            UNVERSIONED_READ_REVISION,
            deadline,
            OwnerRevisionKind.AUTOMATION_GRANT
        );
    }

    public byte[] evidencePolicy(String authorization, UUID id, long deadline) {
        return read(
            authorization,
            "/alert-rules/configurable/evidence-policies/{id}",
            id,
            UNVERSIONED_READ_REVISION,
            deadline,
            OwnerRevisionKind.EVIDENCE_POLICY
        );
    }

    public byte[] confirmedRuleCutover(String authorization, UUID id, long deadline) {
        return read(
            authorization,
            "/alert-rules/configurable/cutover-reviews/{id}/confirmed",
            id,
            UNVERSIONED_READ_REVISION,
            deadline,
            OwnerRevisionKind.RULE_CUTOVER_REVIEW
        );
    }

    public byte[] confirmedRulePause(String authorization, UUID id, long deadline) {
        return read(
            authorization,
            "/alert-rules/configurable/pause-reviews/{id}/confirmed",
            id,
            UNVERSIONED_READ_REVISION,
            deadline,
            OwnerRevisionKind.RULE_PAUSE_REVIEW
        );
    }
}
