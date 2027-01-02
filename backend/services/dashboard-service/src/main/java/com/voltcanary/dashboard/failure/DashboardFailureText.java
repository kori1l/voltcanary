package com.voltcanary.dashboard.failure;

import com.voltcanary.common.web.PlatformLanguage;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.i18n.DashboardMessages;

/** The detail of a failure is written in English; other languages explain its code. */
public final class DashboardFailureText {

    private DashboardFailureText() {}

    public static String of(DashboardFailure failure) {
        return PlatformLanguage.current() == PlatformLanguage.ENGLISH
            ? failure.getMessage()
            : message(failure.code()).text();
    }

    private static DashboardMessages message(DashboardFailureCode code) {
        return switch (code) {
            case ACTOR_INACTIVE -> DashboardMessages.FAILURE_ACTOR_INACTIVE;
            case CONFLICT -> DashboardMessages.FAILURE_CONFLICT;
            case DEPENDENCY_OWNER_UNAVAILABLE -> DashboardMessages.FAILURE_DEPENDENCY_OWNER_UNAVAILABLE;
            case DEPENDENCY_UNAVAILABLE -> DashboardMessages.FAILURE_DEPENDENCY_UNAVAILABLE;
            case INVALID_READ_RESPONSE -> DashboardMessages.FAILURE_INVALID_READ_RESPONSE;
            case LIMIT_EXCEEDED -> DashboardMessages.FAILURE_LIMIT_EXCEEDED;
            case NOT_FOUND -> DashboardMessages.FAILURE_NOT_FOUND;
            case NO_ACCESS -> DashboardMessages.FAILURE_NO_ACCESS;
            case OWNERSHIP_UNAVAILABLE -> DashboardMessages.FAILURE_OWNERSHIP_UNAVAILABLE;
            case PRECONDITION_REQUIRED -> DashboardMessages.FAILURE_PRECONDITION_REQUIRED;
            case QUOTA_EXCEEDED -> DashboardMessages.FAILURE_QUOTA_EXCEEDED;
            case READ_TIMEOUT -> DashboardMessages.FAILURE_READ_TIMEOUT;
            case SNAPSHOT_EXPIRED -> DashboardMessages.FAILURE_SNAPSHOT_EXPIRED;
            case UNAUTHENTICATED -> DashboardMessages.FAILURE_UNAUTHENTICATED;
            case VALIDATION_ERROR -> DashboardMessages.FAILURE_VALIDATION_ERROR;
            case MEASURE_UNAVAILABLE -> DashboardMessages.FAILURE_MEASURE_UNAVAILABLE;
            case UNBOUND_RESOURCE -> DashboardMessages.FAILURE_UNBOUND_RESOURCE;
            case UNSUPPORTED_WIDGET -> DashboardMessages.FAILURE_UNSUPPORTED_WIDGET;
        };
    }
}
