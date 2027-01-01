package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.domain.DashboardCompositionLimits;
import com.voltcanary.aiagent.domain.DashboardOperation;
import com.voltcanary.aiagent.domain.DashboardOperationLimits;
import com.voltcanary.aiagent.domain.DashboardOperationValues;
import com.voltcanary.aiagent.domain.DashboardWidgetRole;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.json.StableOrder;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.common.business.dashboard.DashboardDataFamily;
import com.voltcanary.common.business.dashboard.WidgetSettingType;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Pure lowering to the existing composition seam. No model, persistence or HTTP calls. */
final class DashboardOperationCompiler {

    record Result(
        Map<String, Object> intent,
        Map<String, Set<String>> allowedChanges,
        List<Map<String, Object>> expectedOutcomes,
        boolean responsiveReflow,
        Integer restoreSteps
    ) {}

    private static final String SHARED_CHART = "time-series";
    private static final Set<String> DATA = Set.of(
        "deviceRefs",
        "sourceRef",
        "vehicleField",
        "metric",
        "unit",
        "reducer"
    );
    private final AuthorizedPlanningContext.Prepared context;
    private final String turnId;
    private final Map<String, String> references = new LinkedHashMap<>();
    private final Map<String, Set<String>> mask = new LinkedHashMap<>();
    private final Set<String> writes = new HashSet<>();
    private final List<Map<String, Object>> outcomes = new ArrayList<>();
    private Map<String, Object> intent;
    private boolean reflow;
    private boolean emptyRequested;
    /** An edit of a dashboard that is already empty, such as a rename, may leave it empty. */
    private boolean startedEmpty;

    private DashboardOperationCompiler(AuthorizedPlanningContext.Prepared context, String turnId) {
        this.context = context;
        this.turnId = turnId;
        if (context.context().get("previousDashboardIntent") instanceof Map<?, ?> previous) {
            if (!(previous.get("widgets") instanceof List<?>)) {
                throw invalid("Legacy template must first be selected as a composition");
            }
            intent = copy(previous);
            startedEmpty = widgets().isEmpty();
        } else {
            intent = new LinkedHashMap<>();
            intent.put("name", context.context().getOrDefault("name", ""));
            intent.put("period", DashboardOperationProtocol.DEFAULT_PERIOD);
            intent.put(
                "deviceRefs",
                context.context().getOrDefault("selectedDashboardDeviceRefs", List.of())
            );
            intent.put("widgets", List.of());
        }
    }

    static Result compile(
        DashboardOperationProtocol.Envelope envelope,
        AuthorizedPlanningContext.Prepared context,
        String turnId
    ) {
        var compiler = new DashboardOperationCompiler(context, turnId);
        if (envelope.operations().getFirst() instanceof DashboardOperation.Keep) {
            if (
                envelope.operations().size() != 1 ||
                !context.context().containsKey("previousDashboardIntent")
            ) {
                throw invalid("Keep requires a selected saved review and no other edits");
            }
            // Zero selects the current review at the authorized saved-history boundary.
            return new Result(
                Map.of(),
                Map.of(),
                List.of(),
                false,
                DashboardOperationLimits.CURRENT_REVIEW_DISTANCE
            );
        }
        if (envelope.operations().getFirst() instanceof DashboardOperation.Restore restore) {
            if (
                restore.restoreSteps() == null ||
                restore.restoreSteps() < DashboardOperationLimits.MIN_RESTORE_STEPS ||
                restore.restoreSteps() > DashboardOperationLimits.MAX_RESTORE_STEPS
            ) {
                throw invalid("Invalid restoration distance");
            }
            return new Result(Map.of(), Map.of(), List.of(), false, restore.restoreSteps());
        }
        for (var operation : envelope.operations()) {
            compiler.apply(operation);
        }
        int widgetCount = compiler.widgets().size();
        if (compiler.emptyRequested && widgetCount > 0) {
            throw new DashboardPreparationRejected(
                "INVALID_PLAN",
                "DASHBOARD_EMPTY_CONFLICT",
                "leave_empty cannot be combined with widgets. Keep only what the user asked for.",
                true
            );
        }
        if (widgetCount == 0 && !compiler.emptyRequested && !compiler.startedEmpty) {
            throw new DashboardPreparationRejected(
                "INVALID_PLAN",
                "DASHBOARD_WIDGETS_EMPTY",
                "Include at least one widget in the resulting dashboard.",
                true
            );
        }
        if (widgetCount > DashboardCompositionLimits.MAX_WIDGETS) {
            throw new DashboardPreparationRejected(
                "INVALID_PLAN",
                "DASHBOARD_WIDGET_LIMIT_EXCEEDED",
                "The resulting dashboard has " +
                    widgetCount +
                    " widgets; the limit is " +
                    DashboardCompositionLimits.MAX_WIDGETS +
                    ". Preserve the requested content when resolving the limit.",
                true
            );
        }
        if (
            !(compiler.intent.get("deviceRefs") instanceof List<?> devices) ||
            devices.size() > DashboardCompositionLimits.MAX_DEVICES ||
            devices.isEmpty()
        ) {
            throw invalid("Choose 1–20 devices");
        }
        var frozenMask = new LinkedHashMap<String, Set<String>>();
        compiler.mask.forEach((key, fields) -> frozenMask.put(key, Set.copyOf(fields)));
        compiler.outcomes.addAll(
            DashboardOperationExpectations.derive(compiler.intent, compiler.mask, context)
        );
        return new Result(
            Map.copyOf(compiler.intent),
            Map.copyOf(frozenMask),
            List.copyOf(compiler.outcomes),
            compiler.reflow,
            null
        );
    }

    private void apply(DashboardOperation operation) {
        switch (operation) {
            case DashboardOperation.ShowMap value -> show(
                value.id(),
                value.dataRef(),
                value.widgetKey(),
                DashboardWidgetRole.MAP,
                null,
                null,
                null
            );
            case DashboardOperation.ShowCurrent value -> show(
                value.id(),
                value.dataRef(),
                value.widgetKey(),
                DashboardWidgetRole.CURRENT,
                null,
                null,
                null
            );
            case DashboardOperation.ShowHistory value -> show(
                value.id(),
                value.dataRef(),
                value.widgetKey(),
                DashboardWidgetRole.HISTORY,
                value.view(),
                value.period(),
                value.otherDeviceRefs()
            );
            case DashboardOperation.AddNote value -> note(value);
            case DashboardOperation.LeaveEmpty ignored -> emptyRequested = true;
            case DashboardOperation.Place value -> place(value);
            case DashboardOperation.Resize value -> resize(value);
            case DashboardOperation.Presentation value -> present(value);
            case DashboardOperation.RenameWidget value -> {
                bounded(value.title(), DashboardOperationLimits.MAX_TITLE_CHARACTERS);
                String key = target(value.widgetKey());
                write(key, "title");
                patch(key, Map.of("title", value.title()));
            }
            case DashboardOperation.SetData value -> replaceData(value);
            case DashboardOperation.Remove value -> remove(value);
            case DashboardOperation.RenameDashboard value -> {
                bounded(value.name(), DashboardCompositionLimits.MAX_NAME_CHARACTERS);
                write("$dashboard", "name");
                intent.put("name", value.name());
            }
            case DashboardOperation.Period value -> period(value);
            default -> throw invalid("Unsupported operation");
        }
        outcomes.add(Map.of("operationId", operation.id(), "targets", Map.copyOf(references)));
    }

    private void note(DashboardOperation.AddNote value) {
        bounded(value.title(), DashboardOperationLimits.MAX_TITLE_CHARACTERS);
        if (
            value.text() == null ||
            value.text().length() > DashboardOperationLimits.MAX_NOTE_CHARACTERS
        ) {
            throw invalid("Invalid note text");
        }
        var panel = StableOrder.<String, Object>copy(
            Map.of(
                "key",
                newKey(value.id()),
                "type",
                "context-note",
                "title",
                value.title(),
                "text",
                value.text(),
                "width",
                DashboardOperationValues.Width.FULL.wireValue(),
                "height",
                DashboardOperationLimits.NOTE_HEIGHT_ROWS
            )
        );
        add(panel);
        references.put(value.id(), (String) panel.get("key"));
    }

    private void present(DashboardOperation.Presentation value) {
        if (
            value.settings() == null ||
            value.settings().isEmpty() ||
            value.settings().size() > DashboardOperationLimits.MAX_SETTING_PATCHES
        ) {
            throw invalid("Invalid presentation patch");
        }
        var settings = new LinkedHashMap<String, Object>();
        for (var patch : value.settings()) {
            if (patch == null || patch.key() == null || settings.containsKey(patch.key())) {
                throw invalid("Duplicate or invalid setting patch");
            }
            settings.put(patch.key(), patch.value());
        }
        for (String key : targets(value.targets(), true)) {
            validateSettings(widget(key), settings);
            for (String setting : settings.keySet()) {
                write(key, "settings." + setting);
            }
            patch(key, Map.of("settings", settings));
        }
    }

    private void replaceData(DashboardOperation.SetData value) {
        String key = target(value.widgetKey());
        var panel = widget(key);
        var data = resolved(
            value.dataRef(),
            String.valueOf(panel.get("type")),
            (String) panel.get("visualization")
        );
        for (String field : DATA) {
            write(key, field);
        }
        var edit = new LinkedHashMap<String, Object>();
        edit.put("dataRef", value.dataRef());
        // Resolve now for access/type checks; the ordinary compiler resolves again before preparation.
        if (!Objects.equals(data.get("type"), panel.get("type"))) {
            throw invalid("Data replacement cannot switch role");
        }
        patch(key, edit);
        includeDevices(data);
    }

    private void remove(DashboardOperation.Remove value) {
        for (String key : targets(value.targets(), false)) {
            if (mask.containsKey(key)) {
                throw invalid("Removal conflicts with another write to " + key);
            }
            write(key, "removed");
            var panels = new ArrayList<>(widgets());
            panels.removeIf(panel -> key.equals(panel.get("key")));
            intent.put("widgets", panels);
            reflow = true;
        }
    }

    private void period(DashboardOperation.Period value) {
        requirePeriod(value.period());
        if (value.targets() == null || value.targets().isEmpty()) {
            write("$dashboard", "period");
            intent.put("period", value.period().wireValue());
        } else {
            for (String key : targets(value.targets(), false)) {
                write(key, "period");
                patch(key, Map.of("period", value.period().wireValue()));
            }
        }
    }

    private void show(
        String id,
        String dataRef,
        String requestedKey,
        DashboardWidgetRole role,
        DashboardOperationValues.HistoryView view,
        DashboardOperationValues.Period period,
        List<String> otherDeviceRefs
    ) {
        var choice = context
            .refs()
            .stream()
            .filter(
                ref ->
                    ref.kind() == PlanningResourceKind.DASHBOARD_DATA && ref.ref().equals(dataRef)
            )
            .findFirst()
            .orElseThrow(() -> invalid("Expired or unavailable dataRef"));
        if (Boolean.TRUE.equals(choice.summary().get("requiresSourceChoice"))) {
            throw new DashboardSourceChoiceRequired(choice.summary(), context);
        }
        if (!(choice.summary().get("views") instanceof List<?> views)) {
            throw invalid("No supported data view");
        }
        Map<String, Object> existing = requestedKey == null ? null : widget(target(requestedKey));
        var compatible = compatibleViews(views, existing, role, view);
        // The descriptor orders compatible views by the owning service's preference.
        String type = String.valueOf(compatible.getFirst().get("widgetType"));
        String selectedView = selectedView(role, view, compatible.getFirst());
        if (period != null) {
            requirePeriod(period);
        }
        var data = shared(resolved(dataRef, type, selectedView), type, otherDeviceRefs);
        String selectedPeriod =
            period == null ? String.valueOf(intent.get("period")) : period.wireValue();
        if (existing != null && !sameData(existing, data)) {
            throw invalid("Explicit target has different data; use set_data for replacement");
        }
        var selected =
            existing == null ? matching(type, data, selectedPeriod, selectedView) : existing;
        String key;
        if (selected == null) {
            key = newKey(id);
            create(key, data, choice, role, period);
        } else {
            key = String.valueOf(selected.get("key"));
            update(key, selected, view, period);
        }
        references.put(id, key);
        Object effectivePeriod =
            selected != null && period == null
                ? selected.getOrDefault("period", selectedPeriod)
                : selectedPeriod;
        outcomes.add(
            Map.of(
                "role",
                role.name(),
                "widgetKey",
                key,
                "dataChoiceId",
                choice.resourceId(),
                "period",
                effectivePeriod
            )
        );
    }

    private static List<? extends Map<?, ?>> compatibleViews(
        List<?> views,
        Map<String, Object> existing,
        DashboardWidgetRole role,
        DashboardOperationValues.HistoryView view
    ) {
        List<? extends Map<?, ?>> compatible = views
            .stream()
            .filter(
                item ->
                    item instanceof Map<?, ?> candidate &&
                    role.supports(candidate.get("widgetType")) &&
                    (existing == null ||
                        Objects.equals(existing.get("type"), candidate.get("widgetType"))) &&
                    (view == null ||
                        (candidate.get("visualizations") instanceof List<?> modes &&
                            modes.contains(view.wireValue())))
            )
            .map(item -> (Map<?, ?>) item)
            .toList();
        if (compatible.isEmpty()) {
            throw invalid("Requested role/view is unavailable; use an offered compatible view");
        }
        return compatible;
    }

    /** A history without a requested view is a line where the owner offers one. */
    private static String selectedView(
        DashboardWidgetRole role,
        DashboardOperationValues.HistoryView view,
        Map<?, ?> compatible
    ) {
        if (view != null) {
            return view.wireValue();
        }
        if (
            role != DashboardWidgetRole.HISTORY ||
            !(compatible.get("visualizations") instanceof List<?> modes) ||
            modes.isEmpty()
        ) {
            return null;
        }
        String line = DashboardOperationValues.HistoryView.LINE.wireValue();
        return modes.contains(line) ? line : String.valueOf(modes.getFirst());
    }

    /** The one widget that already shows this data, or null when a new one is needed. */
    private Map<String, Object> matching(
        String type,
        Map<String, Object> data,
        String period,
        String view
    ) {
        var matches = widgets()
            .stream()
            .filter(
                panel ->
                    type.equals(panel.get("type")) &&
                    sameData(panel, data) &&
                    Objects.equals(panel.getOrDefault("period", intent.get("period")), period) &&
                    (view == null ||
                        view.equals(
                            panel.getOrDefault(
                                "visualization",
                                type.equals("vehicle-timeline")
                                    ? DashboardOperationValues.HistoryView.LIST.wireValue()
                                    : DashboardOperationValues.HistoryView.LINE.wireValue()
                            )
                        ))
            )
            .toList();
        if (matches.size() > 1) {
            throw invalid("Multiple matching widgets; choose an existing widgetKey");
        }
        return matches.isEmpty() ? null : matches.getFirst();
    }

    private void create(
        String key,
        Map<String, Object> data,
        AuthorizedPlanningContext.ResourceRef choice,
        DashboardWidgetRole role,
        DashboardOperationValues.Period period
    ) {
        var panel = StableOrder.copy(data);
        panel.remove("_resolvedDataChoiceId");
        panel.put("key", key);
        panel.put(
            "title",
            String.valueOf(
                choice
                    .summary()
                    .getOrDefault(
                        "label",
                        choice.summary().getOrDefault("key", AssistantMessages.MAP.text())
                    )
            )
        );
        panel.put("width", role.defaultWidth().wireValue());
        panel.put("height", role.defaultHeight());
        if (role == DashboardWidgetRole.CURRENT) {
            panel.put("settings", Map.of("compact", true));
        }
        if (period != null) {
            panel.put("period", period.wireValue());
        }
        add(panel);
    }

    private void update(
        String key,
        Map<String, Object> selected,
        DashboardOperationValues.HistoryView view,
        DashboardOperationValues.Period period
    ) {
        if (view != null && !view.wireValue().equals(selected.get("visualization"))) {
            write(key, "visualization");
            patch(key, Map.of("visualization", view.wireValue()));
        }
        if (
            period != null &&
            !Objects.equals(
                selected.getOrDefault("period", intent.get("period")),
                period.wireValue()
            )
        ) {
            write(key, "period");
            patch(key, Map.of("period", period.wireValue()));
        }
    }

    /** Adds devices to one chart. Each must record the same metric and unit, or nothing at all yet. */
    private Map<String, Object> shared(
        Map<String, Object> data,
        String type,
        List<String> otherDeviceRefs
    ) {
        if (otherDeviceRefs == null || otherDeviceRefs.isEmpty()) {
            return data;
        }
        if (!SHARED_CHART.equals(type) || data.get("metric") == null) {
            throw invalid("Only a registered numeric metric chart can combine devices");
        }
        var devices = new LinkedHashSet<Object>((List<?>) data.get("deviceRefs"));
        for (String device : otherDeviceRefs) {
            boolean known = context
                .refs()
                .stream()
                .anyMatch(
                    ref -> ref.kind() == PlanningResourceKind.DEVICE && ref.ref().equals(device)
                );
            var recorded = context
                .refs()
                .stream()
                .filter(
                    ref ->
                        ref.kind() == PlanningResourceKind.DASHBOARD_DATA &&
                        device.equals(ref.summary().get("deviceRef")) &&
                        DashboardCapabilityContext.readFamily(ref.summary()) ==
                            DashboardDataFamily.REGISTERED_NUMERIC_METRIC
                )
                .map(AuthorizedPlanningContext.ResourceRef::summary)
                .toList();
            boolean sameMetric = recorded
                .stream()
                .anyMatch(
                    item ->
                        Objects.equals(item.get("key"), data.get("metric")) &&
                        Objects.equals(item.get("unit"), data.get("unit"))
                );
            if (!known || !devices.add(device) || (!recorded.isEmpty() && !sameMetric)) {
                throw invalid(
                    "A shared chart needs different selected devices with the same metric and unit"
                );
            }
        }
        var combined = StableOrder.copy(data);
        combined.put("deviceRefs", List.copyOf(devices));
        return combined;
    }

    private Map<String, Object> resolved(String ref, String type, String view) {
        var values = new LinkedHashMap<String, Object>();
        values.put("dataRef", ref);
        values.put("type", type);
        if (view != null) {
            values.put("visualization", view);
        }
        return copy(DashboardDataReferences.resolve(values, context));
    }

    private boolean sameData(Map<String, Object> panel, Map<String, Object> data) {
        // Existing compositions store expanded bindings; never compare expired opaque dataRef tokens.
        Map<String, Object> normalized = copy(DashboardDataReferences.resolve(panel, context));
        return DATA.stream()
            .filter(field -> !field.equals("reducer"))
            .allMatch(field ->
                Objects.equals(
                    normalized.getOrDefault(
                        field,
                        field.equals("deviceRefs") ? intent.get("deviceRefs") : null
                    ),
                    data.get(field)
                )
            );
    }

    private void place(DashboardOperation.Place value) {
        List<String> keys = targets(value.targets(), false);
        if (value.position() == null) {
            throw invalid("Invalid placement");
        }
        var move = new LinkedHashMap<String, Object>();
        move.put("keys", keys);
        move.put("position", value.position().compositionPosition());
        if (value.position().needsAnchor()) {
            String anchor = target(value.anchor());
            if (keys.contains(anchor)) {
                throw invalid("Placement anchor cannot belong to the moved group");
            }
            move.put("anchor", anchor);
        } else if (value.anchor() != null) {
            throw invalid("TOP/BOTTOM cannot include an anchor");
        }
        for (String key : keys) {
            write(key, "order");
        }
        intent = DashboardIntentEdits.apply(Map.of("moveWidgets", move), intent);
        reflow = true;
    }

    private void resize(DashboardOperation.Resize value) {
        if (value.width() == null && value.height() == null && value.heightPercent() == null) {
            throw invalid("Empty size change");
        }
        if (
            value.height() != null &&
            (value.height() < DashboardCompositionLimits.MIN_HEIGHT_ROWS ||
                value.height() > DashboardCompositionLimits.MAX_HEIGHT_ROWS ||
                value.heightPercent() != null)
        ) {
            throw invalid("Invalid row height");
        }
        if (
            value.heightPercent() != null &&
            (value.heightPercent() < DashboardOperationLimits.MIN_HEIGHT_PERCENT ||
                value.heightPercent() > DashboardOperationLimits.MAX_HEIGHT_PERCENT)
        ) {
            throw invalid("Height percentage must be 1–400");
        }
        for (String key : targets(value.targets(), false)) {
            var edit = new LinkedHashMap<String, Object>();
            if (value.width() != null) {
                write(key, "width");
                edit.put("width", value.width().wireValue());
            }
            if (value.height() != null || value.heightPercent() != null) {
                write(key, "height");
                int base = (
                    (Number) widget(key).getOrDefault(
                        "height",
                        DashboardCompositionLimits.DEFAULT_HEIGHT_ROWS
                    )
                ).intValue();
                int height =
                    value.height() == null
                        ? Math.max(
                              DashboardCompositionLimits.MIN_HEIGHT_ROWS,
                              Math.min(
                                  DashboardCompositionLimits.MAX_HEIGHT_ROWS,
                                  Math.round(
                                      (base * value.heightPercent()) /
                                          DashboardOperationLimits.PERCENT_SCALE
                                  )
                              )
                          )
                        : value.height();
                edit.put("height", height);
                outcomes.add(
                    Map.of(
                        "widgetKey",
                        key,
                        "height",
                        height,
                        "previousHeight",
                        base,
                        "quantizedToRows",
                        true
                    )
                );
            }
            patch(key, edit);
        }
        reflow = true;
    }

    private void validateSettings(Map<String, Object> widget, Map<String, Object> settings) {
        var descriptor = context
            .refs()
            .stream()
            .filter(
                ref ->
                    ref.kind() == PlanningResourceKind.WIDGET_DESCRIPTOR &&
                    ref.resourceId().equals(widget.get("type"))
            )
            .findFirst()
            .orElseThrow(() -> invalid("Widget descriptor is unavailable"));
        if (!(descriptor.summary().get("settings") instanceof List<?> offered)) {
            throw invalid("Settings descriptor unavailable");
        }
        for (var entry : settings.entrySet()) {
            var setting = offered
                .stream()
                .filter(
                    item ->
                        item instanceof Map<?, ?> declared &&
                        Objects.equals(declared.get("key"), entry.getKey())
                )
                .map(item -> (Map<?, ?>) item)
                .findFirst()
                .orElseThrow(() -> invalid("Unsupported setting " + entry.getKey()));
            Object value = entry.getValue();
            if (value == null) {
                continue;
            }
            WidgetSettingType type;
            try {
                type = WidgetSettingType.fromWire(String.valueOf(setting.get("type")));
            } catch (IllegalArgumentException failure) {
                throw invalid("Invalid setting type or value");
            }
            boolean valid = switch (type) {
                case BOOLEAN, AUTO_BOOLEAN -> value instanceof Boolean;
                case TEXT -> value instanceof String text &&
                    setting.get("maxLength") instanceof Number max &&
                    text.length() <= max.intValue();
                case SELECT -> setting.get("choices") instanceof List<?> choices &&
                    choices
                        .stream()
                        .anyMatch(
                            item ->
                                item instanceof Map<?, ?> choice &&
                                Objects.equals(choice.get("value"), value)
                        );
                case FIELD_SET -> value instanceof List<?> fields &&
                    fields.size() <= DashboardOperationLimits.MAX_FIELD_SET_ENTRIES &&
                    fields
                        .stream()
                        .allMatch(
                            field ->
                                field instanceof String text &&
                                text.matches(DashboardOperationLimits.FIELD_PATTERN)
                        );
            };
            if (!valid) {
                throw invalid("Invalid setting type or value");
            }
        }
    }

    private void add(Map<String, Object> panel) {
        String key = String.valueOf(panel.get("key"));
        if (
            widgets()
                .stream()
                .anyMatch(existing -> key.equals(existing.get("key")))
        ) {
            throw invalid("Generated widget key collision");
        }
        var panels = new ArrayList<>(widgets());
        panels.add(panel);
        intent.put("widgets", panels);
        includeDevices(panel);
        mask.put(key, new LinkedHashSet<>(Set.of("created")));
        reflow = true;
    }

    private void includeDevices(Map<String, Object> panel) {
        // Grow only from server-resolved devices; preserve scope used by unrelated widgets.
        var previousDevices = (List<?>) intent.get("deviceRefs");
        var devices = new LinkedHashSet<Object>(previousDevices);
        int previousSize = devices.size();
        if (panel.get("deviceRefs") instanceof List<?> selected) {
            devices.addAll(selected);
        }
        intent.put("deviceRefs", List.copyOf(devices));
        if (devices.size() != previousSize) {
            // Legacy panels can inherit the root selection. Expanding it must not
            // change their effective binding. Replacement dataRef resolves separately.
            var panels = widgets();
            for (var existing : panels) {
                if (!existing.containsKey("deviceRefs") && !existing.containsKey("dataRef")) {
                    existing.put("deviceRefs", List.copyOf(previousDevices));
                }
            }
            intent.put("widgets", panels);
            mask.computeIfAbsent("$dashboard", ignored -> new LinkedHashSet<>()).add("deviceRefs");
        }
    }

    private void patch(String key, Map<String, Object> changes) {
        var edit = StableOrder.copy(changes);
        edit.put("key", key);
        intent = DashboardIntentEdits.apply(Map.of("widgetEdits", List.of(edit)), intent);
    }

    private void write(String key, String field) {
        if (
            !writes.add(key + ":" + field) || mask.getOrDefault(key, Set.of()).contains("removed")
        ) {
            throw invalid("Conflicting writes to " + key + "." + field);
        }
        mask.computeIfAbsent(key, ignored -> new LinkedHashSet<>()).add(field);
    }

    private String target(String token) {
        if (token == null) {
            throw invalid("Missing widget target");
        }
        String key = token.startsWith("@") ? references.get(token.substring(1)) : token;
        if (
            key == null ||
            widgets()
                .stream()
                .noneMatch(panel -> key.equals(panel.get("key")))
        ) {
            throw invalid("Unknown, removed or forward widget reference");
        }
        return key;
    }

    private List<String> targets(List<String> supplied, boolean all) {
        if (
            supplied == null ||
            supplied.isEmpty() ||
            supplied.size() > DashboardCompositionLimits.MAX_WIDGETS
        ) {
            throw invalid("Choose 1–" + DashboardCompositionLimits.MAX_WIDGETS + " targets");
        }
        if (all && supplied.equals(List.of(DashboardOperationLimits.ALL_TARGETS))) {
            return widgets()
                .stream()
                .map(panel -> String.valueOf(panel.get("key")))
                .toList();
        }
        List<String> keys = supplied.stream().map(this::target).toList();
        if (new HashSet<>(keys).size() != keys.size()) {
            throw invalid("Duplicate widget targets");
        }
        return keys;
    }

    private Map<String, Object> widget(String key) {
        return widgets()
            .stream()
            .filter(panel -> key.equals(panel.get("key")))
            .findFirst()
            .orElseThrow(() -> invalid("Widget unavailable"));
    }

    private List<Map<String, Object>> widgets() {
        return ((List<?>) intent.get("widgets"))
            .stream()
            .map(item -> copy((Map<?, ?>) item))
            .toList();
    }

    private String newKey(String id) {
        return (
            "w_" +
            UUID.nameUUIDFromBytes((turnId + ":" + id).getBytes(StandardCharsets.UTF_8))
                .toString()
                .replace("-", "")
        );
    }

    private static void bounded(String text, int maximum) {
        if (text == null || text.isBlank() || text.length() > maximum) {
            throw invalid("Invalid bounded title");
        }
    }

    private static void requirePeriod(DashboardOperationValues.Period value) {
        if (value == null) {
            throw invalid("Unsupported period");
        }
    }

    private static Map<String, Object> copy(Map<?, ?> values) {
        var result = new LinkedHashMap<String, Object>();
        StableOrder.of(values).forEach((key, value) -> result.put((String) key, value));
        return result;
    }

    private static DashboardPreparationRejected invalid(String message) {
        return DashboardOperationProtocol.invalid(message);
    }
}
