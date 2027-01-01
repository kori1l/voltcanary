package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.AnalyticsFailure;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.util.UUID;

/** Reads the user id that the gateway sends with an authenticated request. */
public final class AuthenticatedUser {

    private AuthenticatedUser() {}

    public static UUID id(String userId) {
        if (userId != null) {
            try {
                return UUID.fromString(userId);
            } catch (IllegalArgumentException malformed) {
                throw missing(malformed);
            }
        }
        throw missing(null);
    }

    private static ApplicationFailure missing(Throwable cause) {
        return new ApplicationFailure(
            AnalyticsFailure.USER_REQUIRED,
            "Missing authenticated user",
            cause
        );
    }
}
