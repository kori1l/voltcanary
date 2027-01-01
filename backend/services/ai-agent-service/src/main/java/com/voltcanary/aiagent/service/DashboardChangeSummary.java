package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.domain.DashboardOperationValues.Period;
import com.voltcanary.aiagent.domain.outcome.DashboardChangeMask;
import com.voltcanary.aiagent.domain.outcome.DashboardDifference;
import com.voltcanary.aiagent.domain.outcome.DashboardField;
import com.voltcanary.aiagent.domain.outcome.PreparedDefinition;
import com.voltcanary.aiagent.domain.outcome.WidgetField;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.RefinementChangeKind;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Readable form of verified differences. Nothing here comes from the model's own description. */
final class DashboardChangeSummary {

    private static final String LINE_SEPARATOR = "\n";
    private static final String LIST_ITEM = "- ";
    private static final String TITLE = "title";
    private static final String WIDGETS = "widgets";
    private static final String WIDGET_ID = "id";
    private static final List<String> QUERY = List.of("query");
    private static final List<String> BINDING = List.of("binding");

    private DashboardChangeSummary() {}

    /** One entry for each widget and category, in the order the verifier found them. */
    static List<AssistantProtocol.RefinementChange> changes(
        PreparedDefinition base,
        PreparedDefinition candidate,
        List<DashboardDifference> differences,
        DashboardChangeMask mask
    ) {
        var before = titles(base.definition());
        var after = titles(candidate.definition());
        var result = new LinkedHashMap<List<Object>, AssistantProtocol.RefinementChange>();
        boolean reflowed = false;
        for (var difference : differences) {
            String id = difference.widgetId();
            var kind = kind(difference, mask);
            if (kind == null) {
                continue;
            }
            if (kind == RefinementChangeKind.LAYOUT_REFLOWED) {
                reflowed = true;
                continue;
            }
            boolean described = switch (kind) {
                case DASHBOARD_RENAMED, DASHBOARD_PERIOD, WIDGET_RENAMED, WIDGET_PERIOD -> true;
                default -> false;
            };
            result.putIfAbsent(
                id == null ? List.of(kind) : List.of(kind, id),
                new AssistantProtocol.RefinementChange(
                    kind,
                    id,
                    id == null ? null : after.getOrDefault(id, before.getOrDefault(id, id)),
                    described ? text(difference.before()) : null,
                    described ? text(difference.after()) : null
                )
            );
        }
        var changes = new ArrayList<>(result.values());
        if (reflowed) {
            changes.add(
                new AssistantProtocol.RefinementChange(
                    RefinementChangeKind.LAYOUT_REFLOWED,
                    null,
                    null,
                    null,
                    null
                )
            );
        }
        return changes.stream().limit(AssistantProtocol.MAX_REFINEMENT_CHANGES).toList();
    }

    static String text(
        AssistantMessages heading,
        List<AssistantProtocol.RefinementChange> changes
    ) {
        var lines = new ArrayList<String>();
        lines.add(heading.text());
        changes.forEach(change -> lines.add(LIST_ITEM + line(change)));
        return String.join(LINE_SEPARATOR, lines);
    }

    private static String line(AssistantProtocol.RefinementChange change) {
        return switch (change.kind()) {
            case DASHBOARD_RENAMED -> AssistantMessages.REFINEMENT_DASHBOARD_RENAMED.text().formatted(
                change.before(),
                change.after()
            );
            case DASHBOARD_PERIOD -> AssistantMessages.REFINEMENT_DASHBOARD_PERIOD.text().formatted(
                period(change.before()),
                period(change.after())
            );
            case WIDGET_ADDED -> titled(AssistantMessages.REFINEMENT_WIDGET_ADDED, change);
            case WIDGET_REMOVED -> titled(AssistantMessages.REFINEMENT_WIDGET_REMOVED, change);
            case WIDGET_RENAMED -> AssistantMessages.REFINEMENT_WIDGET_RENAMED.text().formatted(
                change.before(),
                change.after()
            );
            case WIDGET_DATA -> titled(AssistantMessages.REFINEMENT_WIDGET_DATA, change);
            case WIDGET_PERIOD -> AssistantMessages.REFINEMENT_WIDGET_PERIOD.text().formatted(
                change.title(),
                period(change.before()),
                period(change.after())
            );
            case WIDGET_DISPLAY -> titled(AssistantMessages.REFINEMENT_WIDGET_DISPLAY, change);
            case WIDGET_TEXT -> titled(AssistantMessages.REFINEMENT_WIDGET_TEXT, change);
            case WIDGET_MOVED -> titled(AssistantMessages.REFINEMENT_WIDGET_MOVED, change);
            case WIDGET_RESIZED -> titled(AssistantMessages.REFINEMENT_WIDGET_RESIZED, change);
            case LAYOUT_REFLOWED -> AssistantMessages.REFINEMENT_LAYOUT_REFLOWED.text();
        };
    }

    private static String titled(
        AssistantMessages message,
        AssistantProtocol.RefinementChange change
    ) {
        return message.text().formatted(change.title());
    }

    private static RefinementChangeKind kind(
        DashboardDifference difference,
        DashboardChangeMask mask
    ) {
        var path = difference.path();
        return switch (difference.kind()) {
            case DASHBOARD_FIELD -> under(path, DashboardField.NAME.path())
                ? RefinementChangeKind.DASHBOARD_RENAMED
                : under(path, DashboardField.PERIOD.path())
                  ? RefinementChangeKind.DASHBOARD_PERIOD
                  : null; // The device scope only follows an added widget.
            case WIDGET_CREATED -> RefinementChangeKind.WIDGET_ADDED;
            case WIDGET_REMOVED -> RefinementChangeKind.WIDGET_REMOVED;
            case WIDGET_FIELD -> widgetField(path);
            case LAYOUT_PLACEMENT -> placement(difference, mask);
        };
    }

    private static RefinementChangeKind widgetField(List<String> path) {
        if (under(path, WidgetField.TITLE.valuePath())) {
            return RefinementChangeKind.WIDGET_RENAMED;
        }
        if (under(path, WidgetField.PERIOD.valuePath())) {
            return RefinementChangeKind.WIDGET_PERIOD;
        }
        if (under(path, WidgetField.TEXT.valuePath())) {
            return RefinementChangeKind.WIDGET_TEXT;
        }
        if (
            under(path, QUERY) ||
            under(path, BINDING) ||
            under(path, WidgetField.VEHICLE_FIELD.valuePath())
        ) {
            return RefinementChangeKind.WIDGET_DATA;
        }
        return RefinementChangeKind.WIDGET_DISPLAY;
    }

    /** A widget that no operation placed or resized only made room for the others. */
    private static RefinementChangeKind placement(
        DashboardDifference difference,
        DashboardChangeMask mask
    ) {
        var changes = mask.widgets().get(difference.widgetId());
        if (changes == null) {
            return RefinementChangeKind.LAYOUT_REFLOWED;
        }
        if (difference.changesSize()) {
            return RefinementChangeKind.WIDGET_RESIZED;
        }
        return changes.fields().contains(WidgetField.ORDER)
            ? RefinementChangeKind.WIDGET_MOVED
            : RefinementChangeKind.LAYOUT_REFLOWED;
    }

    private static boolean under(List<String> path, List<String> parent) {
        return path.size() >= parent.size() && path.subList(0, parent.size()).equals(parent);
    }

    private static String text(JsonNode value) {
        return value == null || value.isNull() || value.isMissingNode() ? null : value.asText();
    }

    private static String period(String wire) {
        if (wire == null) {
            return AssistantMessages.REFINEMENT_PERIOD_UNSET.text();
        }
        return (switch (Period.fromWire(wire)) {
            case LAST_1_HOUR -> AssistantMessages.REFINEMENT_PERIOD_LAST_1_HOUR;
            case LAST_6_HOURS -> AssistantMessages.REFINEMENT_PERIOD_LAST_6_HOURS;
            case LAST_24_HOURS -> AssistantMessages.REFINEMENT_PERIOD_LAST_24_HOURS;
            case LAST_7_DAYS -> AssistantMessages.REFINEMENT_PERIOD_LAST_7_DAYS;
            case LAST_30_DAYS -> AssistantMessages.REFINEMENT_PERIOD_LAST_30_DAYS;
        }).text();
    }

    private static Map<String, String> titles(JsonNode definition) {
        var result = new LinkedHashMap<String, String>();
        for (var widget : definition.path(WIDGETS)) {
            String title = widget.path(TITLE).asText();
            if (!title.isBlank()) {
                result.put(widget.path(WIDGET_ID).asText(), title);
            }
        }
        return result;
    }
}
