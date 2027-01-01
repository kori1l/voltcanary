package com.voltcanary.aiagent.domain.outcome;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Indexed definition shared by all checks. */
final class DefinitionView {

    static final List<String> TYPE = List.of("type");
    private static final String WIDGETS = "widgets";
    private static final String WIDGET_ID = "id";
    private static final String LAYOUTS = "layouts";

    private final JsonNode definition;
    private final Map<String, JsonNode> widgets;
    private final DashboardLayouts layouts;

    private DefinitionView(
        JsonNode definition,
        Map<String, JsonNode> widgets,
        DashboardLayouts layouts
    ) {
        this.definition = definition;
        this.widgets = widgets;
        this.layouts = layouts;
    }

    static DefinitionView read(
        PreparedDefinition prepared,
        Consumer<VerificationFailure> failures
    ) {
        var definition = prepared.definition();
        var widgets = new LinkedHashMap<String, JsonNode>();
        if (!definition.path(WIDGETS).isArray()) {
            failures.accept(VerificationFailure.of(VerificationCheck.WIDGET_IDENTITY));
        }
        for (var widget : definition.path(WIDGETS)) {
            var id = widget.path(WIDGET_ID);
            if (
                !id.isTextual() ||
                id.textValue().isBlank() ||
                widgets.putIfAbsent(id.textValue(), widget) != null
            ) {
                failures.accept(VerificationFailure.of(VerificationCheck.WIDGET_IDENTITY));
            }
        }
        return new DefinitionView(
            definition,
            widgets,
            DashboardLayouts.read(definition.path(LAYOUTS), widgets.keySet(), failures)
        );
    }

    /** Definition order. */
    Map<String, JsonNode> widgets() {
        return widgets;
    }

    DashboardLayouts layouts() {
        return layouts;
    }

    JsonNode rawLayout(DashboardBreakpoint breakpoint) {
        return definition.path(LAYOUTS).path(breakpoint.wireValue());
    }

    JsonNode value(DashboardField field) {
        return JsonDifferences.at(definition, field.path());
    }

    /** Everything except widgets and layouts, which have their own checks. */
    JsonNode root() {
        return ((ObjectNode) definition).deepCopy().without(Set.of(WIDGETS, LAYOUTS));
    }

    boolean sameAs(DefinitionView other) {
        return JsonDifferences.same(definition, other.definition);
    }
}
