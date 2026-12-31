package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.ResourceRef;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Repeats a reviewed dashboard intent with the references that are valid in this planning step. */
final class PreviousDashboardHint {

    private static final List<String> RETAINED_FIELDS = List.of(
        "name",
        "period",
        "panelLayout",
        "metricKeys",
        "templateVersion"
    );
    private static final List<String> RETAINED_WIDGET_FIELDS = List.of(
        "key",
        "type",
        "title",
        "metric",
        "unit",
        "visualization",
        "reducer",
        "text",
        "width",
        "height",
        "period",
        "showTitle",
        "showMapDetails",
        "showMapNotices",
        "compact",
        "vehicleField",
        "settings"
    );

    private PreviousDashboardHint() {}

    static Map<String, Object> of(
        Map<?, ?> previous,
        List<ResourceRef> refs,
        Map<String, String> deviceRefs,
        List<Object> offeredRefs
    ) {
        Map<String, Object> hint = new LinkedHashMap<>();
        for (String key : RETAINED_FIELDS) {
            if (previous.get(key) != null) {
                hint.put(key, previous.get(key));
            }
        }
        refs.stream()
            .filter(
                ref ->
                    ref.kind() == PlanningResourceKind.TEMPLATE &&
                    ref.resourceId().equals(previous.get("templateId"))
            )
            .findFirst()
            .ifPresent(ref -> hint.put("templateRef", ref.ref()));
        hint.put(
            "deviceRefs",
            previous.get("deviceIds") instanceof List<?> ids
                ? ids
                      .stream()
                      .map(String::valueOf)
                      .map(deviceRefs::get)
                      .filter(Objects::nonNull)
                      .toList()
                : offeredRefs
        );
        if (previous.get("widgets") instanceof List<?> widgets) {
            List<Map<String, Object>> renewed = new ArrayList<>();
            for (Object item : widgets) {
                if (item instanceof Map<?, ?> widget) {
                    renewed.add(widget(widget, refs, deviceRefs));
                }
            }
            hint.put("widgets", renewed);
        }
        return Map.copyOf(hint);
    }

    private static Map<String, Object> widget(
        Map<?, ?> widget,
        List<ResourceRef> refs,
        Map<String, String> deviceRefs
    ) {
        var copy = new LinkedHashMap<String, Object>();
        for (String key : RETAINED_WIDGET_FIELDS) {
            if (widget.get(key) != null) {
                copy.put(key, widget.get(key));
            }
        }
        if (widget.get("deviceIds") instanceof List<?> ids) {
            copy.put(
                "deviceRefs",
                ids
                    .stream()
                    .map(String::valueOf)
                    .map(deviceRefs::get)
                    .filter(Objects::nonNull)
                    .toList()
            );
        }
        if (widget.get("sourceId") instanceof String id) {
            refs.stream()
                .filter(
                    ref -> ref.kind() == PlanningResourceKind.SOURCE && ref.resourceId().equals(id)
                )
                .findFirst()
                .ifPresent(ref -> copy.put("sourceRef", ref.ref()));
        }
        return copy;
    }
}
