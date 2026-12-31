package com.voltcanary.identity.domain;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.identity.i18n.IdentityMessages;
import com.voltcanary.identity.i18n.UserFacing;

/** Expected failure of this service together with the text that its user sees. */
public class IdentityApplicationFailure extends ApplicationFailure implements UserFacing {

    private final IdentityMessages userMessage;

    IdentityApplicationFailure(
        IdentityFailure code,
        IdentityMessages userMessage,
        Throwable cause
    ) {
        super(code, userMessage.english(), cause);
        this.userMessage = userMessage;
    }

    @Override
    public IdentityMessages userMessage() {
        return userMessage;
    }
}
