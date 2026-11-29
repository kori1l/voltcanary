package com.voltcanary.common.web;

import static com.voltcanary.common.web.ConfigurableOwnerReads.MAX_BYTES;

import com.voltcanary.common.web.ConfigurableOwnerReads.Failure;
import java.util.UUID;

final class RuleAuthorityOwnerClient extends OwnerRevisionClient {

    RuleAuthorityOwnerClient(BoundedOwnerTransport transport) {
        super(transport);
    }

    public byte[] workerGrantDescription(String assertion, UUID id, long epoch, long deadline) {
        if (
            assertion == null ||
            assertion.isBlank() ||
            assertion.length() > 4096 ||
            id == null ||
            epoch < 1
        ) {
            throw new Failure("OWNER_AUTHENTICATION_REQUIRED");
        }
        if (System.nanoTime() - deadline >= 0) throw new Failure("OWNER_SNAPSHOT_EXPIRED");
        try {
            return transport.exchange(
                org.springframework.http.HttpMethod.GET,
                "/internal/vcl/grants/{id}?grantEpoch={epoch}",
                new Object[] { id, epoch },
                "X-VCL-Worker-Assertion",
                assertion,
                null,
                deadline,
                status -> {
                    if (status == 401 || status == 403) throw new Failure("OWNER_ACCESS_REVOKED");
                    if (status == 404) throw new Failure("AUTOMATION_GRANT_UNAVAILABLE");
                    if (status == 409) throw new Failure("AUTOMATION_GRANT_INACTIVE");
                    if (status != 200) throw new Failure("GRANT_OWNER_UNAVAILABLE");
                }
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure("GRANT_OWNER_UNAVAILABLE");
        }
    }

    public byte[] workerEvidencePolicy(String assertion, UUID id, long deadline) {
        if (assertion == null || assertion.isBlank() || assertion.length() > 4096 || id == null) {
            throw new Failure("OWNER_AUTHENTICATION_REQUIRED");
        }
        if (System.nanoTime() - deadline >= 0) throw new Failure("OWNER_SNAPSHOT_EXPIRED");
        try {
            return transport.exchange(
                org.springframework.http.HttpMethod.GET,
                "/internal/vcl/evidence-policies/{id}?revision=1",
                new Object[] { id },
                "X-VCL-Worker-Assertion",
                assertion,
                null,
                deadline,
                status -> {
                    if (status == 401 || status == 403) throw new Failure("OWNER_ACCESS_REVOKED");
                    if (status == 404) throw new Failure("EVIDENCE_POLICY_UNAVAILABLE");
                    if (status == 409) throw new Failure("EVIDENCE_POLICY_INACTIVE");
                    if (status != 200) throw new Failure("POLICY_OWNER_UNAVAILABLE");
                }
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure("POLICY_OWNER_UNAVAILABLE");
        }
    }

    public byte[] workerWindowAlertEffect(String assertion, UUID id, byte[] body, long deadline) {
        return workerWindowAlert(assertion, id, body, deadline, "");
    }

    public byte[] workerWindowAlertReceipt(String assertion, UUID id, byte[] body, long deadline) {
        return workerWindowAlert(assertion, id, body, deadline, "/receipt");
    }

    public byte[] workerWindowAlertSettlement(
        String assertion,
        UUID id,
        byte[] body,
        long deadline
    ) {
        return workerWindowAlert(assertion, id, body, deadline, "/settlement");
    }

    private byte[] workerWindowAlert(
        String assertion,
        UUID id,
        byte[] body,
        long deadline,
        String suffix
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
                "/internal/vcl/window-alert-proposals/{id}" + suffix,
                new Object[] { id },
                "X-VCL-Worker-Assertion",
                assertion,
                body,
                deadline,
                status -> {
                    if (status == 401 || status == 403) throw new Failure("OWNER_ACCESS_REVOKED");
                    if (status == 409) throw new Failure("ALERT_EFFECT_REFUSED");
                    if (status == 404) throw new Failure("ALERT_EFFECT_RECEIPT_UNAVAILABLE");
                    if (status != 200) throw new Failure("ALERT_EFFECT_OWNER_UNAVAILABLE");
                }
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure("ALERT_EFFECT_OWNER_UNAVAILABLE");
        }
    }

    public byte[] automationGrant(String authorization, UUID id, long deadline) {
        return read(
            authorization,
            "/alert-rules/configurable/grants/{id}",
            id,
            1,
            deadline,
            "AUTOMATION_GRANT"
        );
    }

    public byte[] evidencePolicy(String authorization, UUID id, long deadline) {
        return read(
            authorization,
            "/alert-rules/configurable/evidence-policies/{id}",
            id,
            1,
            deadline,
            "EVIDENCE_POLICY"
        );
    }

    public byte[] confirmedRuleCutover(String authorization, UUID id, long deadline) {
        return read(
            authorization,
            "/alert-rules/configurable/cutover-reviews/{id}/confirmed",
            id,
            1,
            deadline,
            "RULE_CUTOVER_REVIEW"
        );
    }

    public byte[] confirmedRulePause(String authorization, UUID id, long deadline) {
        return read(
            authorization,
            "/alert-rules/configurable/pause-reviews/{id}/confirmed",
            id,
            1,
            deadline,
            "RULE_PAUSE_REVIEW"
        );
    }
}
