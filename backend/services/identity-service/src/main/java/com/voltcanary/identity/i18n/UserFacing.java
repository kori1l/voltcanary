package com.voltcanary.identity.i18n;

/** An exception whose reason may be shown to the user. Its own message stays English for the log. */
public interface UserFacing {
    IdentityMessages userMessage();
}
