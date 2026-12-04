package com.voltcanary.identity.service;

import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.events.identity.UserStatus;

final class IdentityAccountProjection {

    private IdentityAccountProjection() {}

    static AccountStatus status(UserStatus status) {
        return switch (status) {
            case ACTIVE -> AccountStatus.ACTIVE;
            case DELETED -> AccountStatus.DELETED;
            case DISABLED, LOCKED, PENDING_VERIFICATION -> AccountStatus.DISABLED;
        };
    }
}
