package com.voltcanary.alert.notification.domain;

/** Notification admission and persisted/provider text bounds retain independent meanings. */
public final class NotificationTextLimits {

    public static final int ERROR_CODE_CHARACTERS = 100;
    public static final int PROVIDER_RESPONSE_CHARACTERS = 1000;
    public static final int PROVIDER_MESSAGE_ID_CHARACTERS = 255;
    public static final int SAMPLE_TEXT_CHARACTERS = 255;
    public static final int DIAGNOSTIC_SUMMARY_CHARACTERS = 500;
    public static final int CHANNEL_NAME_CHARACTERS = 255;
    public static final int CHANNEL_TYPE_CHARACTERS = 100;
    public static final int CREDENTIAL_REFERENCE_CHARACTERS = 500;
    public static final int MAX_RULE_SUBSCRIPTIONS = 100;

    private NotificationTextLimits() {}
}
