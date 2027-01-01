package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.voltcanary.aiagent.domain.DashboardOperation;
import com.voltcanary.aiagent.domain.DashboardOperationLimits;
import com.voltcanary.aiagent.domain.DashboardWidgetRole;
import com.voltcanary.aiagent.domain.outcome.DashboardChangeMask;
import com.voltcanary.aiagent.domain.outcome.DashboardField;
import com.voltcanary.aiagent.domain.outcome.ExpectedOutcome;
import com.voltcanary.aiagent.domain.outcome.GoalOutcome;
import com.voltcanary.aiagent.domain.outcome.WidgetChanges;
import com.voltcanary.aiagent.domain.outcome.WidgetField;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.common.business.dashboard.DashboardDataFamily;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Typed projection of compiler output for the outcome verifier. Expected facts come from the operations
 * and server-resolved choices, so a compiler lowering mistake does not verify itself.
 */
final class DashboardOutcomeInputs {

    private static final String DASHBOARD_TARGET = "$dashboard";
    private static final String CREATED_TOKEN = "created";
    private static final String REMOVED_TOKEN = "removed";
    private static final String SETTING_PREFIX = "settings.";
    private static final String REFERENCE_PREFIX = "@";
    private static final String PREVIOUS_INTENT = "previousDashboardIntent";
    private static final String OUTCOME_REFERENCES = "targets";
    private static final String WIDGETS = "widgets";
    private static final String WIDGET_KEY = "key";
    private static final String WIDGET_TYPE = "type";
    private static final String CHOICE_DEVICE_ID = "deviceId";
    private static final String CHOICE_SOURCE_ID = "sourceId";
    private static final String CHOICE_KEY = "key";
    private static final String CHOICE_UNIT = "unit";
    private static final String DESCRIPTOR_SETTINGS = "settings";
    private static final String SETTING_KEY = "key";
    private static final String SETTING_DEFAULT = "defaultValue";

    private final DashboardOperationCompiler.Result compiled;
    private final AuthorizedPlanningContext.Prepared context;
    private final ObjectMapper mapper;
    private final Evidence evidence;
    private final Map<String, Object> references = new LinkedHashMap<>();
    /** The last operation on a fact wins, as it does during compilation. */
    private final Map<Object, GoalOutcome> facts = new LinkedHashMap<>();
    private final List<String> order = new ArrayList<>();
    private final Set<String> placementGoals = new HashSet<>();
    private final Set<String> periodGoals = new HashSet<>();
    /** Goals of the operation being projected. */
    private Set<String> goals = Set.of();

    /**
     * Facts that the operations alone do not carry: the goals each operation ID serves and the owner's
     * external source ID for every catalogue source ID.
     */
    record Evidence(Map<String, Set<String>> goalsByOperation, Map<String, String> sources) {
        Evidence {
            goalsByOperation = Map.copyOf(goalsByOperation);
            sources = Map.copyOf(sources);
        }

        private Set<String> goals(DashboardOperation operation) {
            var served = goalsByOperation.get(operation.id());
            if (served == null) {
                throw new IllegalArgumentException("Every operation must serve a goal");
            }
            return served;
        }

        /** An unmapped source keeps its catalogue ID, which no definition holds, and is rejected. */
        private String external(String sourceId) {
            return sources.getOrDefault(sourceId, sourceId);
        }
    }

    private DashboardOutcomeInputs(
        DashboardOperationCompiler.Result compiled,
        AuthorizedPlanningContext.Prepared context,
        Evidence evidence,
        ObjectMapper mapper
    ) {
        this.compiled = compiled;
        this.context = context;
        this.evidence = evidence;
        this.mapper = mapper;
        if (context.context().get(PREVIOUS_INTENT) instanceof Map<?, ?> previous) {
            order.addAll(widgets(previous).keySet());
        }
        for (var outcome : compiled.expectedOutcomes()) {
            if (outcome.get(OUTCOME_REFERENCES) instanceof Map<?, ?> targets) {
                targets.forEach((id, key) -> references.put(String.valueOf(id), key));
            }
        }
    }

    /** Fails closed on every token without a typed owner. */
    static DashboardChangeMask mask(DashboardOperationCompiler.Result compiled) {
        var dashboard = EnumSet.noneOf(DashboardField.class);
        var widgets = new LinkedHashMap<String, WidgetChanges>();
        compiled.allowedChanges().forEach((target, tokens) -> {
            if (DASHBOARD_TARGET.equals(target)) {
                for (String token : tokens) {
                    dashboard.add(
                        DashboardField.recognized(token).orElseThrow(() -> unknown(token))
                    );
                }
            } else {
                widgets.put(target, changes(tokens));
            }
        });
        return new DashboardChangeMask(dashboard, widgets);
    }

    /**
     * Expected facts of one compiled edit, each with the goals of the operations that asked for it.
     * Restoring or keeping a review has no compiled edit and is not projected here.
     */
    static List<GoalOutcome> outcomes(
        DashboardOperationProtocol.Envelope envelope,
        DashboardOperationCompiler.Result compiled,
        AuthorizedPlanningContext.Prepared context,
        Evidence evidence,
        ObjectMapper mapper
    ) {
        if (compiled.restoreSteps() != null) {
            throw new IllegalArgumentException(
                "A restored review is compared with its saved definition"
            );
        }
        var projection = new DashboardOutcomeInputs(compiled, context, evidence, mapper);
        for (var operation : envelope.operations()) {
            projection.goals = evidence.goals(operation);
            projection.project(operation);
        }
        projection.inheritPeriod();
        projection.finalOrder();
        return List.copyOf(projection.facts.values());
    }

    private void project(DashboardOperation operation) {
        switch (operation) {
            case DashboardOperation.ShowMap show -> show(
                show.id(),
                show.dataRef(),
                DashboardWidgetRole.MAP,
                List.of()
            );
            case DashboardOperation.ShowCurrent show -> show(
                show.id(),
                show.dataRef(),
                DashboardWidgetRole.CURRENT,
                List.of()
            );
            case DashboardOperation.ShowHistory show -> {
                String key = show(
                    show.id(),
                    show.dataRef(),
                    DashboardWidgetRole.HISTORY,
                    show.otherDeviceRefs() == null ? List.of() : show.otherDeviceRefs()
                );
                if (show.view() != null) {
                    value(key, WidgetField.VISUALIZATION, show.view().wireValue());
                }
                if (show.period() != null) {
                    value(key, WidgetField.PERIOD, show.period().wireValue());
                }
            }
            case DashboardOperation.AddNote note -> {
                String key = created(note.id());
                expect(new ExpectedOutcome.WidgetPresent(key));
                value(key, WidgetField.TITLE, note.title());
                value(key, WidgetField.TEXT, note.text());
            }
            // The identity check already compares the complete, empty widget list.
            case DashboardOperation.LeaveEmpty ignored -> {
            }
            case DashboardOperation.Place place -> place(place);
            case DashboardOperation.Resize resize -> {
                for (String key : targets(resize.targets())) {
                    if (resize.width() != null) {
                        expect(new ExpectedOutcome.WidgetWidth(key, resize.width()));
                    }
                    // The compiler owns percentage rounding; explicit rows come from the request.
                    if (resize.height() != null || resize.heightPercent() != null) {
                        expect(
                            new ExpectedOutcome.WidgetHeight(
                                key,
                                resize.height() != null
                                    ? resize.height()
                                    : (
                                          (Number) panel(key).get(WidgetField.HEIGHT.wireValue())
                                      ).intValue()
                            )
                        );
                    }
                }
            }
            case DashboardOperation.Presentation presentation -> {
                for (String key : targets(presentation.targets())) {
                    for (var patch : presentation.settings()) {
                        expect(
                            new ExpectedOutcome.WidgetSetting(
                                key,
                                patch.key(),
                                patch.value() == null
                                    ? defaultSetting(key, patch.key())
                                    : mapper.valueToTree(patch.value())
                            )
                        );
                    }
                }
            }
            case DashboardOperation.RenameWidget rename -> value(
                target(rename.widgetKey()),
                WidgetField.TITLE,
                rename.title()
            );
            case DashboardOperation.SetData data -> data(
                target(data.widgetKey()),
                data.dataRef(),
                List.of()
            );
            case DashboardOperation.Remove remove -> {
                for (String key : targets(remove.targets())) {
                    expect(new ExpectedOutcome.WidgetRemoved(key));
                    order.remove(key);
                }
            }
            // The owner stores a trimmed dashboard name.
            case DashboardOperation.RenameDashboard rename -> expect(
                new ExpectedOutcome.DashboardValue(
                    DashboardField.NAME,
                    TextNode.valueOf(rename.name().trim())
                )
            );
            case DashboardOperation.Period period -> {
                if (globalPeriod(period)) {
                    periodGoals.addAll(goals);
                    expect(
                        new ExpectedOutcome.DashboardValue(
                            DashboardField.PERIOD,
                            TextNode.valueOf(period.period().wireValue())
                        )
                    );
                } else {
                    for (String key : targets(period.targets())) {
                        value(key, WidgetField.PERIOD, period.period().wireValue());
                    }
                }
            }
            case DashboardOperation.Restore ignored -> throw notAnEdit();
            case DashboardOperation.Keep ignored -> throw notAnEdit();
        }
    }

    private String show(
        String operationId,
        String dataRef,
        DashboardWidgetRole role,
        List<String> otherDevices
    ) {
        String key = created(operationId);
        expect(new ExpectedOutcome.WidgetRole(key, role));
        data(key, dataRef, otherDevices);
        return key;
    }

    private void data(String key, String dataRef, List<String> otherDevices) {
        var choice = resource(PlanningResourceKind.DASHBOARD_DATA, dataRef).summary();
        var devices = mapper.createArrayNode().add(String.valueOf(choice.get(CHOICE_DEVICE_ID)));
        for (String device : otherDevices) {
            devices.add(resource(PlanningResourceKind.DEVICE, device).resourceId());
        }
        expect(new ExpectedOutcome.WidgetValue(key, WidgetField.DEVICES, devices));
        var family = DashboardCapabilityContext.readFamily(choice);
        if (family == DashboardDataFamily.REGISTERED_NUMERIC_METRIC) {
            value(key, WidgetField.METRIC, (String) choice.get(CHOICE_KEY));
            value(key, WidgetField.UNIT, (String) choice.get(CHOICE_UNIT));
        } else if (family == DashboardDataFamily.RECORDED_VEHICLE_FIELD) {
            if (choice.get(CHOICE_KEY) instanceof String field) {
                value(key, WidgetField.VEHICLE_FIELD, field);
            }
            if (choice.get(CHOICE_SOURCE_ID) instanceof String source) {
                value(key, WidgetField.SOURCE, evidence.external(source));
            }
        }
    }

    private void place(DashboardOperation.Place place) {
        var moved = targets(place.targets());
        order.removeAll(moved);
        int index = switch (place.position()) {
            case TOP -> 0;
            case BOTTOM -> order.size();
            case BEFORE -> order.indexOf(target(place.anchor()));
            case AFTER -> order.indexOf(target(place.anchor())) + 1;
        };
        order.addAll(index, moved);
        placementGoals.addAll(goals);
    }

    private void finalOrder() {
        if (placementGoals.isEmpty()) {
            return;
        }
        goals = placementGoals;
        expect(new ExpectedOutcome.WidgetOrder(order));
    }

    private void inheritPeriod() {
        if (periodGoals.isEmpty()) {
            return;
        }
        goals = periodGoals;
        String period = String.valueOf(compiled.intent().get(DashboardField.PERIOD.wireValue()));
        widgets(compiled.intent()).forEach((key, panel) -> {
            if (panel.get(WidgetField.PERIOD.wireValue()) == null) {
                value(key, WidgetField.PERIOD, period);
            }
        });
    }

    private static boolean globalPeriod(DashboardOperation.Period period) {
        return period.targets() == null || period.targets().isEmpty();
    }

    /** The key issued for an operation. New widgets are appended until they are placed. */
    private String created(String operationId) {
        String key = target(REFERENCE_PREFIX + operationId);
        if (!order.contains(key)) {
            order.add(key);
        }
        return key;
    }

    private String target(String token) {
        Object key = token.startsWith(REFERENCE_PREFIX)
            ? references.get(token.substring(REFERENCE_PREFIX.length()))
            : token;
        if (!(key instanceof String value)) {
            throw new IllegalArgumentException("Operation reference was not compiled");
        }
        return value;
    }

    private List<String> targets(List<String> supplied) {
        return supplied.equals(List.of(DashboardOperationLimits.ALL_TARGETS))
            ? List.copyOf(order)
            : supplied.stream().map(this::target).toList();
    }

    private JsonNode defaultSetting(String key, String setting) {
        var descriptor = context
            .refs()
            .stream()
            .filter(
                ref ->
                    ref.kind() == PlanningResourceKind.WIDGET_DESCRIPTOR &&
                    ref.resourceId().equals(panel(key).get(WIDGET_TYPE))
            )
            .findFirst()
            .orElseThrow();
        for (Object item : (List<?>) descriptor.summary().get(DESCRIPTOR_SETTINGS)) {
            if (
                item instanceof Map<?, ?> declared &&
                setting.equals(declared.get(SETTING_KEY)) &&
                declared.get(SETTING_DEFAULT) != null
            ) {
                return mapper.valueToTree(declared.get(SETTING_DEFAULT));
            }
        }
        return MissingNode.getInstance();
    }

    private AuthorizedPlanningContext.ResourceRef resource(PlanningResourceKind kind, String ref) {
        return context
            .refs()
            .stream()
            .filter(value -> value.kind() == kind && value.ref().equals(ref))
            .findFirst()
            .orElseThrow();
    }

    private Map<?, ?> panel(String key) {
        var panel = widgets(compiled.intent()).get(key);
        if (panel == null) {
            throw new IllegalArgumentException("Compiled widget is unavailable");
        }
        return panel;
    }

    private void value(String key, WidgetField field, String expected) {
        expect(new ExpectedOutcome.WidgetValue(key, field, TextNode.valueOf(expected)));
    }

    private void expect(ExpectedOutcome outcome) {
        facts.merge(
            switch (outcome) {
                case ExpectedOutcome.WidgetValue value -> List.of(value.widgetId(), value.field());
                case ExpectedOutcome.WidgetSetting setting -> List.of(
                    setting.widgetId(),
                    setting.key()
                );
                case ExpectedOutcome.OfWidget widget -> List.of(
                    widget.widgetId(),
                    widget.getClass()
                );
                case ExpectedOutcome.DashboardValue value -> value.field();
                case ExpectedOutcome.WidgetOrder order -> order.getClass();
            },
            new GoalOutcome(goals, outcome),
            DashboardOutcomeInputs::latest
        );
    }

    /** Two goals may ask for the same value; a different value replaces the earlier one. */
    private static GoalOutcome latest(GoalOutcome earlier, GoalOutcome later) {
        if (!earlier.outcome().equals(later.outcome())) {
            return later;
        }
        var shared = new HashSet<>(earlier.goalIds());
        shared.addAll(later.goalIds());
        return new GoalOutcome(shared, later.outcome());
    }

    private static Map<String, Map<?, ?>> widgets(Map<?, ?> intent) {
        var result = new LinkedHashMap<String, Map<?, ?>>();
        for (Object item : (List<?>) intent.get(WIDGETS)) {
            if (item instanceof Map<?, ?> panel) {
                result.put(String.valueOf(panel.get(WIDGET_KEY)), panel);
            }
        }
        return result;
    }

    private static WidgetChanges changes(Set<String> tokens) {
        // Later edits of a widget created in the same batch are part of its creation.
        if (tokens.contains(CREATED_TOKEN)) {
            return WidgetChanges.created();
        }
        if (tokens.contains(REMOVED_TOKEN)) {
            return WidgetChanges.removed();
        }
        var fields = EnumSet.noneOf(WidgetField.class);
        var settings = new HashSet<String>();
        for (String token : tokens) {
            if (token.startsWith(SETTING_PREFIX)) {
                settings.add(token.substring(SETTING_PREFIX.length()));
            } else {
                fields.add(WidgetField.recognized(token).orElseThrow(() -> unknown(token)));
            }
        }
        return WidgetChanges.edited(fields, settings);
    }

    private static IllegalArgumentException unknown(String token) {
        return new IllegalArgumentException("Compiler mask has no typed field for " + token);
    }

    private static IllegalArgumentException notAnEdit() {
        return new IllegalArgumentException("Restore and keep have no compiled edit");
    }
}
