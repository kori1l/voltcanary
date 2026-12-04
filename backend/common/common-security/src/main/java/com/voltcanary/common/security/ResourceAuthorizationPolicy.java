package com.voltcanary.common.security;

/** Bounded authority snapshots and explicit resource-decision size. */
public final class ResourceAuthorizationPolicy {

    public static final int MAX_DEVICES_PER_DECISION = 500;
    public static final int MAX_TEAM_IDS_PER_SNAPSHOT = 1000;
    public static final long MIN_MEMBERSHIP_REVISION = 0L;

    private ResourceAuthorizationPolicy() {}
}
