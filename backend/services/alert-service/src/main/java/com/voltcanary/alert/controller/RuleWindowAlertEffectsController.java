package com.voltcanary.alert.controller;

import com.voltcanary.alert.configurable.domain.WindowAlertReceipt;
import com.voltcanary.alert.configurable.domain.WindowAlertSettlement;
import com.voltcanary.alert.configurable.port.WindowAlertEffects;
import com.voltcanary.common.security.VclWorkerAssertion;
import com.voltcanary.common.security.VclWorkerOperation;
import com.voltcanary.common.security.VclWorkerRequestMethod;
import com.voltcanary.common.web.VclWorkerIdentityProperties;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class RuleWindowAlertEffectsController {

    private static final int MAX_ATTESTATION_BYTES = 8_192;

    private final WindowAlertEffects effects;
    private final VclWorkerAssertion verifier;

    public RuleWindowAlertEffectsController(
        WindowAlertEffects effects,
        VclWorkerIdentityProperties identity
    ) {
        this.effects = effects;
        verifier = identity.forAudience("alert-service");
    }

    @PostMapping("/internal/vcl/window-alert-proposals/{id}")
    public WindowAlertReceipt apply(
        @RequestHeader(value = VclWorkerAssertion.HEADER, required = false) String assertion,
        @PathVariable UUID id,
        @RequestBody byte[] body
    ) {
        return effects.apply(
            scope(assertion, id, body, VclWorkerOperation.WINDOW_ALERT_EFFECT, ""),
            id,
            body
        );
    }

    @PostMapping("/internal/vcl/window-alert-proposals/{id}/receipt")
    public WindowAlertReceipt receipt(
        @RequestHeader(value = VclWorkerAssertion.HEADER, required = false) String assertion,
        @PathVariable UUID id,
        @RequestBody byte[] body
    ) {
        return effects.reconcile(
            scope(assertion, id, body, VclWorkerOperation.WINDOW_ALERT_RECEIPT, "/receipt"),
            id,
            body
        );
    }

    @PostMapping("/internal/vcl/window-alert-proposals/{id}/settlement")
    public WindowAlertSettlement settlement(
        @RequestHeader(value = VclWorkerAssertion.HEADER, required = false) String assertion,
        @PathVariable UUID id,
        @RequestBody byte[] body
    ) {
        return effects.settle(
            scope(assertion, id, body, VclWorkerOperation.WINDOW_ALERT_SETTLEMENT, "/settlement"),
            id,
            body
        );
    }

    private VclWorkerAssertion.Scope scope(
        String assertion,
        UUID id,
        byte[] body,
        VclWorkerOperation operation,
        String suffix
    ) {
        if (verifier == null || body.length > MAX_ATTESTATION_BYTES) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        try {
            return verifier.verify(
                assertion,
                operation,
                id,
                VclWorkerAssertion.requestDigest(
                    VclWorkerRequestMethod.POST,
                    "/internal/vcl/window-alert-proposals/" + id + suffix,
                    body
                )
            );
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
    }
}
