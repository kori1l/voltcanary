package com.voltcanary.identity.exception;

import com.voltcanary.identity.i18n.IdentityMessages;
import com.voltcanary.identity.i18n.UserFacing;

public class AuthorizationFailedException extends RuntimeException implements UserFacing {

    private final IdentityMessages userMessage;

    public AuthorizationFailedException(IdentityMessages userMessage) {
        super(userMessage.english());
        this.userMessage = userMessage;
    }

    @Override
    public IdentityMessages userMessage() {
        return userMessage;
    }
}
