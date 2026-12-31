package com.voltcanary.device.configurable.domain;

/** Codes that decide how a failed native operation continues, not only what the client reads. */
public final class NativeFailureCodes {

    public static final String ACCOUNT_ACCESS_REVOKED = "ACCOUNT_ACCESS_REVOKED";
    public static final String MIGRATION_PLAN_LIMIT = "MIGRATION_PLAN_LIMIT";
    /** The commit may have happened; the caller must reconcile instead of repeating it. */
    public static final String ROW_COMMIT_UNCERTAIN = "ROW_COMMIT_UNCERTAIN";

    private NativeFailureCodes() {}
}
