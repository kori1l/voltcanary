package com.voltcanary.analytics.service;

import java.time.Duration;

/** All claim, start and commit checks share the same lease horizon. */
final class AnalyticsJobLease {

    static final Duration TTL = Duration.ofMinutes(15);

    private AnalyticsJobLease() {}
}
