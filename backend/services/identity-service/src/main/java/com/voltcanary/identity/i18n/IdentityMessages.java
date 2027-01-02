package com.voltcanary.identity.i18n;

import com.voltcanary.common.web.LocalizedMessages;
import com.voltcanary.common.web.PlatformLanguage;
import java.text.MessageFormat;

/** Texts of this service for people. The resource files hold one line for each constant. */
public enum IdentityMessages {
    INVALID_EMAIL_OR_PASSWORD,
    INVALID_CURRENT_PASSWORD,
    INVALID_ACCESS_TOKEN,
    MISSING_BEARER_TOKEN,
    INVALID_REFRESH_TOKEN,
    REFRESH_TOKEN_REVOKED,
    REFRESH_TOKEN_EXPIRED,
    INVALID_PASSWORD_RESET_TOKEN,
    INVALID_EMAIL_VERIFICATION_TOKEN,
    USER_NOT_FOUND,
    ADMIN_ROLE_REQUIRED,
    BROWSER_ORIGIN_NOT_ALLOWED,
    AMBIGUOUS_BROWSER_SESSION,
    BROWSER_SESSION_UNAVAILABLE,
    SERVICE_AUTHENTICATION_REQUIRED,
    PAGE_OUT_OF_RANGE,
    TOO_MANY_USERS_IN_LIFECYCLE_LOOKUP,
    LIFECYCLE_LOOKUP_RETURNED_NO_BODY,
    LIFECYCLE_LOOKUP_FAILED,
    RECOVERY_MAIL_UNAVAILABLE,
    RECOVERY_ENCRYPTION_UNAVAILABLE,
    WORKSPACE_OPERATION_UNAVAILABLE,
    USER_CHANGED,
    EMAIL_ALREADY_REGISTERED,
    PASSWORD_REQUIRES_MIXED_CHARACTERS,
    REQUEST_VALIDATION_FAILED,
    REQUEST_BODY_INVALID,
    METHOD_NOT_SUPPORTED,
    RESOURCE_NOT_FOUND,
    REQUEST_FAILED,
    INTERNAL_SERVER_ERROR,
    PASSWORD_RESET_REQUESTED,
    PASSWORD_RESET_COMPLETE,
    PASSWORD_CHANGED,
    EMAIL_VERIFICATION_REQUESTED,
    EMAIL_VERIFIED,
    MAIL_PASSWORD_RESET_SUBJECT,
    MAIL_PASSWORD_RESET_BODY,
    MAIL_EMAIL_VERIFICATION_SUBJECT,
    MAIL_EMAIL_VERIFICATION_BODY;

    private static final String BUNDLE = "identity-messages";

    /** @return the text in the language of the current request */
    public String text() {
        return LocalizedMessages.text(BUNDLE, name());
    }

    /** @return the text in the given language, for work that runs after the request */
    public String text(PlatformLanguage language, Object... arguments) {
        return MessageFormat.format(LocalizedMessages.text(BUNDLE, name(), language), arguments);
    }

    /** @return the English text for exceptions and logs, whatever the language of the request */
    public String english() {
        return LocalizedMessages.invariant(BUNDLE, name());
    }
}
