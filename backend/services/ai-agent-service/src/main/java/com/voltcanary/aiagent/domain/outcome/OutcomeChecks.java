package com.voltcanary.aiagent.domain.outcome;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.domain.DashboardWidgetRole;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** Requested facts, exact inventory changes and consistent data bindings of the candidate. */
final class OutcomeChecks {

    private static final List<String> BINDING = List.of("binding");
    private static final List<String> QUERY = List.of("query");
    private static final List<String> SERIES = List.of("query", "series");
    private static final List<String> VEHICLE_SOURCES = List.of("query", "vehicleSources");
    private static final String SERIES_DEVICE = "deviceId";
    private static final String SERIES_METRIC = "metric";

    private OutcomeChecks() {}

    static void verify(
        VerificationInput input,
        DefinitionView base,
        DefinitionView candidate,
        Consumer<VerificationFailure> failures
    ) {
        facts(input, base, candidate, failures);
        inventory(input, base, candidate, failures);
        candidate.widgets().forEach((id, widget) -> {
            if (!consistentBinding(widget)) {
                failures.accept(
                    VerificationFailure.widget(
                        VerificationCheck.WIDGET_BINDING_CONSISTENT,
                        id,
                        QUERY
                    )
                );
            }
        });
    }

    /** Requested facts alone, without a verdict on widgets that the request leaves alone. */
    static void facts(
        VerificationInput input,
        DefinitionView base,
        DefinitionView candidate,
        Consumer<VerificationFailure> failures
    ) {
        for (var expected : input.outcomes()) {
            unmet(expected.outcome(), base, candidate).forEach(failure ->
                failures.accept(failure.forGoals(expected.goalIds()))
            );
        }
    }

    private static Stream<VerificationFailure> unmet(
        ExpectedOutcome outcome,
        DefinitionView base,
        DefinitionView candidate
    ) {
        return switch (outcome) {
            case ExpectedOutcome.WidgetOrder order -> candidate
                .layouts()
                .breakpoints()
                .stream()
                .filter(
                    breakpoint ->
                        !order
                            .widgetIds()
                            .equals(
                                candidate
                                    .layouts()
                                    .order(breakpoint)
                                    .stream()
                                    .filter(order.widgetIds()::contains)
                                    .toList()
                            )
                )
                .map(breakpoint ->
                    VerificationFailure.layout(VerificationCheck.WIDGET_ORDER, breakpoint, null)
                );
            case ExpectedOutcome.DashboardValue value -> failIf(
                !JsonDifferences.same(value.expected(), candidate.value(value.field())),
                VerificationFailure.dashboard(
                    VerificationCheck.DASHBOARD_VALUE,
                    value.field().path()
                )
            );
            case ExpectedOutcome.WidgetRemoved removed -> failIf(
                // An unknown target is a wrong target, not a removal that already happened.
                candidate.widgets().containsKey(removed.widgetId()) ||
                    base == null ||
                    !base.widgets().containsKey(removed.widgetId()),
                VerificationFailure.widget(
                    VerificationCheck.WIDGET_REMOVED,
                    removed.widgetId(),
                    List.of()
                )
            );
            case ExpectedOutcome.OfWidget expected -> {
                var widget = candidate.widgets().get(expected.widgetId());
                yield widget == null
                    ? Stream.of(
                          VerificationFailure.widget(
                              VerificationCheck.WIDGET_PRESENT,
                              expected.widgetId(),
                              List.of()
                          )
                      )
                    : unmetWidget(expected, widget, candidate.layouts());
            }
        };
    }

    private static Stream<VerificationFailure> unmetWidget(
        ExpectedOutcome.OfWidget outcome,
        JsonNode widget,
        DashboardLayouts layouts
    ) {
        String id = outcome.widgetId();
        return switch (outcome) {
            case ExpectedOutcome.WidgetPresent ignored -> Stream.empty();
            case ExpectedOutcome.WidgetRemoved ignored -> Stream.empty();
            case ExpectedOutcome.WidgetRole expected -> failIf(
                !expected
                    .role()
                    .supports(JsonDifferences.at(widget, DefinitionView.TYPE).textValue()),
                VerificationFailure.widget(VerificationCheck.WIDGET_ROLE, id, DefinitionView.TYPE)
            );
            case ExpectedOutcome.WidgetValue expected -> failIf(
                !JsonDifferences.same(
                    expected.expected(),
                    JsonDifferences.at(widget, expected.field().valuePath())
                ),
                VerificationFailure.widget(
                    VerificationCheck.WIDGET_VALUE,
                    id,
                    expected.field().valuePath()
                )
            );
            case ExpectedOutcome.WidgetSetting expected -> {
                var path = WidgetChanges.settingPath(expected.key());
                yield failIf(
                    !JsonDifferences.same(expected.expected(), JsonDifferences.at(widget, path)),
                    VerificationFailure.widget(VerificationCheck.WIDGET_SETTING, id, path)
                );
            }
            case ExpectedOutcome.WidgetWidth expected -> wrongSize(
                id,
                layouts,
                (breakpoint, placement) -> placement.columns() != breakpoint.span(expected.width())
            );
            case ExpectedOutcome.WidgetHeight expected -> wrongSize(
                id,
                layouts,
                (breakpoint, placement) -> placement.rows() != expected.rows()
            );
        };
    }

    private static Stream<VerificationFailure> wrongSize(
        String id,
        DashboardLayouts layouts,
        BiPredicate<DashboardBreakpoint, DashboardLayouts.Placement> wrong
    ) {
        return layouts
            .breakpoints()
            .stream()
            .filter(breakpoint -> wrong.test(breakpoint, layouts.find(breakpoint, id)))
            .map(breakpoint ->
                VerificationFailure.layout(VerificationCheck.WIDGET_SIZE, breakpoint, id)
            );
    }

    private static Stream<VerificationFailure> failIf(boolean unmet, VerificationFailure failure) {
        return unmet ? Stream.of(failure) : Stream.empty();
    }

    /** Actual additions and removals must match both the compiler mask and a requested outcome. */
    private static void inventory(
        VerificationInput input,
        DefinitionView base,
        DefinitionView candidate,
        Consumer<VerificationFailure> failures
    ) {
        var before = base == null ? Set.<String>of() : base.widgets().keySet();
        var after = candidate.widgets();
        for (String id : before) {
            boolean requested =
                input.mask().permits(id, WidgetChanges.Kind.REMOVE) &&
                input
                    .outcomes()
                    .stream()
                    .anyMatch(
                        expected ->
                            expected.outcome() instanceof ExpectedOutcome.WidgetRemoved removed &&
                            removed.widgetId().equals(id)
                    );
            if (!after.containsKey(id) && !requested) {
                failures.accept(
                    VerificationFailure.widget(VerificationCheck.REMOVAL_REQUESTED, id, List.of())
                );
            }
        }
        for (String id : after.keySet()) {
            if (before.contains(id)) {
                continue;
            }
            boolean requested =
                input.mask().permits(id, WidgetChanges.Kind.CREATE) &&
                input
                    .outcomes()
                    .stream()
                    .anyMatch(
                        expected ->
                            (expected.outcome() instanceof ExpectedOutcome.WidgetPresent present &&
                                present.widgetId().equals(id)) ||
                            (expected.outcome() instanceof ExpectedOutcome.WidgetRole role &&
                                role.widgetId().equals(id))
                    );
            if (!requested) {
                failures.accept(
                    VerificationFailure.widget(VerificationCheck.CREATION_REQUESTED, id, List.of())
                );
            }
            boolean duplicate = after
                .entrySet()
                .stream()
                .anyMatch(
                    other -> !other.getKey().equals(id) && sameView(other.getValue(), after.get(id))
                );
            if (duplicate) {
                failures.accept(
                    VerificationFailure.widget(
                        VerificationCheck.EXISTING_WIDGET_REUSED,
                        id,
                        List.of()
                    )
                );
            }
        }
    }

    /** The same role over the same data, period and view adds nothing to the dashboard. */
    private static boolean sameView(JsonNode first, JsonNode second) {
        String type = JsonDifferences.at(first, DefinitionView.TYPE).textValue();
        return (
            Arrays.stream(DashboardWidgetRole.values()).anyMatch(role -> role.supports(type)) &&
            Stream.of(
                DefinitionView.TYPE,
                BINDING,
                QUERY,
                WidgetField.VISUALIZATION.valuePath(),
                WidgetField.VEHICLE_FIELD.valuePath()
            ).allMatch(path ->
                JsonDifferences.same(
                    JsonDifferences.at(first, path),
                    JsonDifferences.at(second, path)
                )
            )
        );
    }

    /** Query series and per-device sources must describe the devices and metric shown by the binding. */
    private static boolean consistentBinding(JsonNode widget) {
        var devices = JsonDifferences.at(widget, WidgetField.DEVICES.valuePath());
        var series = JsonDifferences.at(widget, SERIES);
        if (!series.isMissingNode()) {
            if (!series.isArray() || series.size() != devices.size()) {
                return false;
            }
            var metric = JsonDifferences.at(widget, WidgetField.METRIC.valuePath());
            for (int index = 0; index < series.size(); index++) {
                var item = series.get(index);
                if (
                    !item.path(SERIES_DEVICE).equals(devices.path(index)) ||
                    !item.path(SERIES_METRIC).equals(metric)
                ) {
                    return false;
                }
            }
        }
        var sources = JsonDifferences.at(widget, VEHICLE_SOURCES);
        if (sources.isMissingNode()) {
            return true;
        }
        if (!sources.isObject() || sources.size() != devices.size()) {
            return false;
        }
        for (var device : devices) {
            if (!sources.has(device.asText())) {
                return false;
            }
        }
        return true;
    }
}
