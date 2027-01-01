package com.voltcanary.common.web;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;

/** Shared secret with which services identify themselves to each other. */
public final class InternalServiceToken {

    public static final String HEADER = "X-Internal-Service-Token";
    public static final String PROPERTY = "INTERNAL_SERVICE_TOKEN";

    /** Values from this repository. Anyone can read them, so they protect nothing. */
    private static final Set<String> PUBLISHED = Set.of(
        "dev-internal-token",
        "change_me_internal_token"
    );

    private InternalServiceToken() {}

    /** An unset secret matches nothing. The comparison takes the same time for every input. */
    public static boolean matches(String expected, String supplied) {
        return (
            expected != null &&
            !expected.isBlank() &&
            supplied != null &&
            MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8)
            )
        );
    }

    static boolean isPublished(String token) {
        return PUBLISHED.contains(token.strip());
    }
}
