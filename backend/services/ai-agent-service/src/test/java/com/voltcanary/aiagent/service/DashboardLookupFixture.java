package com.voltcanary.aiagent.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.when;

import com.voltcanary.aiagent.service.ExplicitDashboardLookup;
import java.util.Optional;

/** Lets composed scenarios supply the owner's answer about a dashboard named by its ID. */
public final class DashboardLookupFixture {

    private DashboardLookupFixture() {}

    public static void answer(
        AuthorizedPlanningContext contexts,
        ExplicitDashboardLookup lookup
    ) {
        when(
            contexts.dashboardLookup(contains(lookup.dashboardId().toString()), any())
        ).thenReturn(Optional.of(lookup));
    }
}
