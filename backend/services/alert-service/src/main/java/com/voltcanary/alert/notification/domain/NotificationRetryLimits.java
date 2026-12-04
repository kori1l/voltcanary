package com.voltcanary.alert.notification.domain;

public final class NotificationRetryLimits {

    public static final int MIN_ATTEMPTS = 1;
    public static final int FIRST_RETRY_NUMBER = 1;
    public static final int UNCONFIGURED_MAX_ATTEMPTS = 0;
    public static final long MIN_DELAY_MILLIS = 0L;

    private NotificationRetryLimits() {}
}
