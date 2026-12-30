package com.voltcanary.aiagent.domain.outcome;

import java.util.List;
import java.util.Set;

/** Bounded safe diagnostic. It names the location and never carries definition values. */
public record VerificationFailure(
    VerificationCheck check,
    String widgetId,
    DashboardBreakpoint breakpoint,
    List<String> path,
    Set<String> goalIds
) {
    public VerificationFailure {
        path = List.copyOf(path);
        goalIds = Set.copyOf(goalIds);
    }

    public VerificationFault fault() {
        return check.fault();
    }

    static VerificationFailure of(VerificationCheck check) {
        return new VerificationFailure(check, null, null, List.of(), Set.of());
    }

    static VerificationFailure widget(VerificationCheck check, String widgetId, List<String> path) {
        return new VerificationFailure(check, widgetId, null, path, Set.of());
    }

    static VerificationFailure layout(
        VerificationCheck check,
        DashboardBreakpoint breakpoint,
        String widgetId
    ) {
        return new VerificationFailure(check, widgetId, breakpoint, List.of(), Set.of());
    }

    static VerificationFailure dashboard(VerificationCheck check, List<String> path) {
        return new VerificationFailure(check, null, null, path, Set.of());
    }

    static VerificationFailure goal(VerificationCheck check, String goalId) {
        return new VerificationFailure(check, null, null, List.of(), Set.of(goalId));
    }

    VerificationFailure forGoals(Set<String> goals) {
        return new VerificationFailure(check, widgetId, breakpoint, path, goals);
    }
}
