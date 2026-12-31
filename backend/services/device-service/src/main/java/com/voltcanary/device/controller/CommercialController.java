package com.voltcanary.device.controller;

import static com.voltcanary.common.web.Commercial.ROOT;

import com.voltcanary.common.web.Commercial.DemoState;
import com.voltcanary.common.web.Commercial.Permit;
import com.voltcanary.common.web.Commercial.Request;
import com.voltcanary.common.web.Commercial.Retention;
import com.voltcanary.common.web.Commercial.Settlement;
import com.voltcanary.common.web.InternalServiceToken;
import com.voltcanary.device.commercial.Agreements;
import com.voltcanary.device.commercial.CommercialPolicy;
import com.voltcanary.device.commercial.TemporaryDemos;
import com.voltcanary.device.commercial.TrialCleanup;
import com.voltcanary.device.commercial.UsageLedger;
import com.voltcanary.device.config.InternalServiceAuth;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequiredArgsConstructor
@RequestMapping(ROOT)
public class CommercialController {

    private static final String OPERATOR_TOKEN = "X-Commercial-Operator";
    private static final String ACTOR = "X-Operator-Id";
    private final InternalServiceAuth internal;
    private final UsageLedger ledger;
    private final Agreements agreements;
    private final CommercialPolicy policy;

    @PostMapping("/reserve")
    public Permit reserve(
        @RequestHeader(InternalServiceAuth.HEADER) String token,
        @RequestBody Request request
    ) {
        internal.require(token);
        return ledger.reserve(request);
    }

    public record SimulatorRuns(List<UsageLedger.SimulatorRun> runs) {}

    @PostMapping("/simulator-runs/reserve")
    public List<UsageLedger.SimulatorPermit> reserveSimulatorRuns(
        @RequestHeader(InternalServiceAuth.HEADER) String token,
        @RequestBody SimulatorRuns request
    ) {
        internal.require(token);
        return ledger.reserveSimulatorRuns(request.runs());
    }

    @PostMapping("/settle")
    public void settle(
        @RequestHeader(InternalServiceAuth.HEADER) String token,
        @RequestBody Settlement result
    ) {
        internal.require(token);
        ledger.finish(result);
    }

    private final TrialCleanup cleanup;

    @GetMapping("/retention")
    public List<Retention> retention(@RequestHeader(InternalServiceAuth.HEADER) String token) {
        internal.require(token);
        return cleanup.retention();
    }

    private final TemporaryDemos demos;

    @GetMapping("/accounts/{account}/devices/{device}/demo")
    public DemoState demo(
        @RequestHeader(InternalServiceAuth.HEADER) String token,
        @PathVariable("account") UUID account,
        @PathVariable("device") UUID device
    ) {
        internal.require(token);
        return demos.state(account, device);
    }

    @PostMapping("/agreements")
    public void provision(
        @RequestHeader(OPERATOR_TOKEN) String token,
        @RequestHeader(ACTOR) UUID actor,
        @RequestBody Agreements.Provision request
    ) {
        operator(token);
        agreements.provision(actor, request);
    }

    @GetMapping("/accounts/{id}")
    public List<Agreements.Revision> revisions(
        @RequestHeader(OPERATOR_TOKEN) String token,
        @PathVariable("id") UUID id
    ) {
        operator(token);
        return agreements.revisions(id);
    }

    @PutMapping("/stop")
    public void stop(
        @RequestHeader(OPERATOR_TOKEN) String token,
        @RequestHeader(ACTOR) UUID actor,
        @RequestParam("enabled") boolean enabled
    ) {
        operator(token);
        agreements.stop(actor, enabled);
    }

    @PostMapping("/reconcile")
    public void reconcile(
        @RequestHeader(OPERATOR_TOKEN) String token,
        @RequestHeader(ACTOR) UUID actor
    ) {
        operator(token);
        ledger.reconcile();
        agreements.recordReconciliation(actor);
    }

    private void operator(String token) {
        if (!InternalServiceToken.matches(policy.getOperatorToken(), token)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }
}
