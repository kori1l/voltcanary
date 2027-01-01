package com.voltcanary.aiagent.domain.outcome;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashSet;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/** Everything outside the compiler mask must equal the selected base. */
final class PreservationChecks {

    private PreservationChecks() {}

    static void verify(
        VerificationInput input,
        DefinitionView base,
        DefinitionView candidate,
        Consumer<VerificationFailure> failures,
        Consumer<DashboardDifference> differences
    ) {
        dashboard(input.mask(), base, candidate, failures, differences);
        var requested = input
            .outcomes()
            .stream()
            .map(GoalOutcome::outcome)
            .filter(ExpectedOutcome.OfWidget.class::isInstance)
            .map(outcome -> ((ExpectedOutcome.OfWidget) outcome).widgetId())
            .collect(Collectors.toSet());
        base.widgets().forEach((id, before) -> {
            var after = candidate.widgets().get(id);
            if (after == null) {
                differences.accept(
                    inventory(DashboardDifference.Kind.WIDGET_REMOVED, id, before, null)
                );
                return;
            }
            boolean unrequested = false;
            for (var change : JsonDifferences.between(before, after)) {
                differences.accept(
                    new DashboardDifference(
                        DashboardDifference.Kind.WIDGET_FIELD,
                        id,
                        null,
                        change.path(),
                        change.before(),
                        change.after()
                    )
                );
                if (inheritedPeriod(input.mask(), base, candidate, change)) {
                    continue;
                }
                var allowed = input.mask().widgets().get(id);
                if (allowed == null || !allowed.permits(change.path())) {
                    failures.accept(
                        VerificationFailure.widget(
                            VerificationCheck.WIDGET_FIELD_PRESERVED,
                            id,
                            change.path()
                        )
                    );
                } else {
                    unrequested |= !requested.contains(id);
                }
            }
            // The writer owns the mask, so a permitted field still needs a requested outcome.
            if (unrequested) {
                failures.accept(
                    VerificationFailure.widget(VerificationCheck.CHANGE_REQUESTED, id, List.of())
                );
            }
        });
        candidate.widgets().forEach((id, after) -> {
            if (!base.widgets().containsKey(id)) {
                differences.accept(
                    inventory(DashboardDifference.Kind.WIDGET_CREATED, id, null, after)
                );
            }
        });
        if (
            !untouchedOrder(input.mask(), base, candidate).equals(
                untouchedOrder(input.mask(), candidate, base)
            )
        ) {
            failures.accept(VerificationFailure.of(VerificationCheck.WIDGET_SEQUENCE_PRESERVED));
        }
    }

    private static void dashboard(
        DashboardChangeMask mask,
        DefinitionView base,
        DefinitionView candidate,
        Consumer<VerificationFailure> failures,
        Consumer<DashboardDifference> differences
    ) {
        for (var change : JsonDifferences.between(base.root(), candidate.root())) {
            differences.accept(
                new DashboardDifference(
                    DashboardDifference.Kind.DASHBOARD_FIELD,
                    null,
                    null,
                    change.path(),
                    change.before(),
                    change.after()
                )
            );
            boolean allowed = mask
                .dashboard()
                .stream()
                .anyMatch(
                    field ->
                        field.path().equals(change.path()) &&
                        (field != DashboardField.DEVICES ||
                            grows(change.before(), change.after(), candidate))
                );
            if (!allowed) {
                failures.accept(
                    VerificationFailure.dashboard(
                        VerificationCheck.DASHBOARD_FIELD_PRESERVED,
                        change.path()
                    )
                );
            }
        }
    }

    /** A widget without its own period follows an explicitly changed dashboard period. */
    private static boolean inheritedPeriod(
        DashboardChangeMask mask,
        DefinitionView base,
        DefinitionView candidate,
        JsonDifferences.Difference change
    ) {
        return (
            mask.dashboard().contains(DashboardField.PERIOD) &&
            change.path().equals(WidgetField.PERIOD.valuePath()) &&
            change.before().equals(base.value(DashboardField.PERIOD)) &&
            change.after().equals(candidate.value(DashboardField.PERIOD))
        );
    }

    /** The scope keeps every earlier device and gains only devices that a widget actually shows. */
    private static boolean grows(JsonNode before, JsonNode after, DefinitionView candidate) {
        if (!before.isArray() || !after.isArray()) {
            return false;
        }
        var explained = new HashSet<JsonNode>();
        before.forEach(explained::add);
        for (var widget : candidate.widgets().values()) {
            JsonDifferences.at(widget, WidgetField.DEVICES.valuePath()).forEach(explained::add);
        }
        var devices = StreamSupport.stream(after.spliterator(), false).toList();
        return (
            explained.containsAll(devices) &&
            StreamSupport.stream(before.spliterator(), false).allMatch(devices::contains)
        );
    }

    private static List<String> untouchedOrder(
        DashboardChangeMask mask,
        DefinitionView view,
        DefinitionView other
    ) {
        return view
            .widgets()
            .keySet()
            .stream()
            .filter(id -> other.widgets().containsKey(id) && !mask.movable(id))
            .toList();
    }

    private static DashboardDifference inventory(
        DashboardDifference.Kind kind,
        String id,
        JsonNode before,
        JsonNode after
    ) {
        return new DashboardDifference(kind, id, null, List.of(), before, after);
    }
}
