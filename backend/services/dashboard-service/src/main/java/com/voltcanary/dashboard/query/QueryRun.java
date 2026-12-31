package com.voltcanary.dashboard.query;

import com.voltcanary.dashboard.domain.DashboardActor;
import java.time.Instant;
import java.util.UUID;

/** Who asks for which dashboard, and the moment that all panels of the answer share. */
record QueryRun(
    String authorization,
    DashboardActor actor,
    UUID dashboardId,
    int revision,
    DashboardWidgetQueries.Request request,
    Instant asOf
) {}
