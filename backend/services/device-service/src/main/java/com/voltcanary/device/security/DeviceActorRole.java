package com.voltcanary.device.security;

import com.voltcanary.common.security.UserRole;

/** Device application actor projection; worker authority comes from its verified assertion. */
public enum DeviceActorRole {
    USER,
    ADMIN,
    SUPPORT,
    VCL_WORKER;

    public static DeviceActorRole fromUserRole(UserRole role) {
        return switch (role) {
            case USER -> USER;
            case ADMIN -> ADMIN;
            case SUPPORT -> SUPPORT;
        };
    }

    public UserRole userRole() {
        return switch (this) {
            case USER -> UserRole.USER;
            case ADMIN -> UserRole.ADMIN;
            case SUPPORT -> UserRole.SUPPORT;
            case VCL_WORKER -> throw new IllegalStateException(
                "Worker authority is not a user token role"
            );
        };
    }
}
