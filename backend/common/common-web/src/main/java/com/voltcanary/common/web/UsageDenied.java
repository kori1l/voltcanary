package com.voltcanary.common.web;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class UsageDenied extends ResponseStatusException {

    private final Commercial.Decision decision;

    public UsageDenied(Commercial.Decision decision) {
        super(
            switch (decision.reason()) {
                case CONFLICT -> HttpStatus.CONFLICT;
                case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.TOO_MANY_REQUESTS;
            },
            decision.reason().name()
        );
        this.decision = decision;
        getBody().setProperty("allowance", decision);
    }

    public Commercial.Decision decision() {
        return decision;
    }
}
