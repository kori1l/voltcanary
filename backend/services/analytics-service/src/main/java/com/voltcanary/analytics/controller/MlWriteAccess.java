package com.voltcanary.analytics.controller;

import com.voltcanary.common.security.UserRole;
import java.util.EnumSet;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Platform permission only; every operation must also check actual resource ownership. */
final class MlWriteAccess {

    private static final EnumSet<UserRole> WRITERS = EnumSet.of(UserRole.USER, UserRole.ADMIN);

    private MlWriteAccess() {}

    static void require(UserRole role, String reason) {
        if (!WRITERS.contains(role)) throw new ResponseStatusException(
            HttpStatus.FORBIDDEN,
            reason
        );
    }
}
