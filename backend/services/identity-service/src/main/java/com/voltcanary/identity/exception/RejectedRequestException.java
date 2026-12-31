package com.voltcanary.identity.exception;

import com.voltcanary.identity.i18n.IdentityMessages;
import com.voltcanary.identity.i18n.UserFacing;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** The HTTP layer refused the request before a service was called. */
public class RejectedRequestException extends ResponseStatusException implements UserFacing {

    private final IdentityMessages userMessage;

    public RejectedRequestException(HttpStatus status, IdentityMessages userMessage) {
        super(status, userMessage.english());
        this.userMessage = userMessage;
    }

    @Override
    public IdentityMessages userMessage() {
        return userMessage;
    }
}
