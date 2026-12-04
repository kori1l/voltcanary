package com.voltcanary.common.security;

public enum WorkspaceRole {
    OWNER,
    MANAGER,
    MEMBER;

    public static WorkspaceRole fromWire(String value) {
        return valueOf(value);
    }

    public boolean canManage() {
        return switch (this) {
            case OWNER, MANAGER -> true;
            case MEMBER -> false;
        };
    }
}
