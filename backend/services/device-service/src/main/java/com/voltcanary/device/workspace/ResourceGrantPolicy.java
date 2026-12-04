package com.voltcanary.device.workspace;

import com.voltcanary.common.security.ResourceAuthorizationPolicy;

/** Owner admission and bounded-read policy for explicit resource grants. */
public final class ResourceGrantPolicy {

    public static final int MAX_GRANTS_PER_ACCOUNT = 1000;
    public static final int MAX_AUTHORIZED_DEVICES =
        ResourceAuthorizationPolicy.MAX_DEVICES_PER_DECISION;
    public static final int DEVICE_OVERFLOW_PROBE_ROWS = MAX_AUTHORIZED_DEVICES + 1;
    public static final int MAX_AUDIT_ROWS = 100;
    public static final int REVISION_INCREMENT = 1;

    private ResourceGrantPolicy() {}
}
