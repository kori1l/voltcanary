package com.voltcanary.dashboard.query;

import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import java.util.Arrays;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Preserve failure locations without logging remote bodies, SQL values or credentials in messages. */
final class QueryFailureDiagnostics {

    private static final Logger LOG = LoggerFactory.getLogger(QueryFailureDiagnostics.class);

    private QueryFailureDiagnostics() {}

    /** The caller gave up or the service stops: no further panel is worth waiting for. */
    static DashboardFailure interrupted() {
        Thread.currentThread().interrupt();
        return new DashboardFailure(
            DashboardFailureCode.DEPENDENCY_UNAVAILABLE,
            "Query was interrupted"
        );
    }

    static void unexpected(UUID dashboardId, String widgetId, String phase, Exception failure) {
        Throwable cause = failure;
        for (
            int depth = 0;
            depth < 8 && cause.getCause() != null && cause.getCause() != cause;
            depth++
        ) {
            cause = cause.getCause();
        }
        var sites = Arrays.stream(cause.getStackTrace())
            .filter(frame -> frame.getClassName().startsWith("com.voltcanary."))
            .limit(6)
            .map(StackTraceElement::toString)
            .toList();
        LOG.warn(
            "dashboardQueryFailure dashboardId={} widgetId={} phase={} failureType={} causeType={} sites={}",
            dashboardId,
            widgetId,
            phase,
            failure.getClass().getName(),
            cause.getClass().getName(),
            sites
        );
        if (failure instanceof InterruptedException) {
            Thread.currentThread().interrupt();
        }
    }
}
