package com.voltcanary.dashboard.templates;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.dashboard.domain.CapabilityPeriod;
import com.voltcanary.dashboard.domain.DashboardDefinition;
import com.voltcanary.dashboard.domain.DashboardDefinition.Widget;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.WidgetLimits;
import com.voltcanary.dashboard.domain.WidgetSettingKey;
import com.voltcanary.dashboard.domain.WidgetType;
import com.voltcanary.dashboard.port.TemplateDeviceCatalogue;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class DashboardTemplateAssembler {

    private static final int DEFINITION_VERSION = 1;
    private static final int WIDGET_TYPE_VERSION = 1;
    private static final String WIDGET_ID_PREFIX = "template-";

    private final ObjectMapper mapper;

    public DashboardDefinition assemble(
        DashboardTaskTemplates.Template template,
        String name,
        CapabilityPeriod period,
        List<TemplateDeviceCatalogue.Device> devices,
        Set<String> metricKeys
    ) {
        return assemble(template, name, period, devices, metricKeys, null);
    }

    public DashboardDefinition assemble(
        DashboardTaskTemplates.Template template,
        String name,
        CapabilityPeriod period,
        List<TemplateDeviceCatalogue.Device> devices,
        Set<String> metricKeys,
        List<DashboardTemplateLayout.Panel> panelLayout
    ) {
        var parts = new DefinitionParts(mapper);
        List<UUID> ids = devices.stream().map(TemplateDeviceCatalogue.Device::id).toList();
        List<Widget> widgets = new ArrayList<>();
        List<DashboardTemplateLayout.Panel> sizes = new ArrayList<>();
        for (var panel : new DashboardTemplateLayout().select(template, panelLayout)) {
            if (!selected(panel, metricKeys)) {
                continue;
            }
            var size = size(panel, panelLayout);
            for (var device : measured(template, panel, devices)) {
                String id = WIDGET_ID_PREFIX + widgets.size();
                widgets.add(widget(id, panel, device, parts.scope(ids), parts.time(period)));
                sizes.add(new DashboardTemplateLayout.Panel(id, size.width(), size.height()));
            }
        }
        requireWidgetCount(widgets.size());
        return new DashboardDefinition(
            DEFINITION_VERSION,
            name.trim(),
            template.task(),
            parts.context(ids, period),
            List.of(),
            List.copyOf(widgets),
            parts.layouts(sizes)
        );
    }

    /** A panel without a metric, or without a restriction of the metrics, is always selected. */
    static boolean selected(DashboardTaskTemplates.Panel panel, Set<String> metricKeys) {
        return (
            panel.metric() == null || metricKeys.isEmpty() || metricKeys.contains(panel.metric())
        );
    }

    /** The overview of all devices repeats its value card; every other panel shows one device. */
    static List<TemplateDeviceCatalogue.Device> measured(
        DashboardTaskTemplates.Template template,
        DashboardTaskTemplates.Panel panel,
        List<TemplateDeviceCatalogue.Device> devices
    ) {
        return TaskTemplateId.MY_DEVICES.is(template) &&
            WidgetType.of(panel.type()) == WidgetType.LATEST_VALUE
            ? devices
            : List.of(devices.getFirst());
    }

    private static DashboardTemplateLayout.Panel size(
        DashboardTaskTemplates.Panel panel,
        List<DashboardTemplateLayout.Panel> panelLayout
    ) {
        if (panelLayout == null) {
            return new DashboardTemplateLayout.Panel(panel.key(), null, null);
        }
        return panelLayout
            .stream()
            .filter(item -> item.key().equals(panel.key()))
            .findFirst()
            .orElseThrow();
    }

    private Widget widget(
        String id,
        DashboardTaskTemplates.Panel panel,
        TemplateDeviceCatalogue.Device device,
        ObjectNode allDevices,
        ObjectNode time
    ) {
        ObjectNode query = mapper.valueToTree(panel.query());
        if (panel.metric() != null) {
            query.put("metric", panel.metric());
            query.put("unit", panel.unit());
        }
        if (WidgetType.of(panel.type()) == WidgetType.TIME_SERIES) {
            query.set("time", time);
            query.set(
                "series",
                mapper.valueToTree(
                    List.of(Map.of("deviceId", device.id(), "metric", panel.metric()))
                )
            );
        }
        String title = panel.title() + (panel.metric() != null ? " · " + device.name() : "");
        return new Widget(
            id,
            panel.type(),
            WIDGET_TYPE_VERSION,
            title.substring(0, Math.min(WidgetLimits.MAX_TITLE_CHARACTERS, title.length())),
            TemplateSlot.PRIMARY.is(panel.slot())
                ? new DefinitionParts(mapper).scope(List.of(device.id()))
                : allDevices,
            query,
            mapper.createObjectNode().put(WidgetSettingKey.SHOW_TITLE.wireValue(), true),
            mapper.createObjectNode().put("href", panel.drillDown()),
            mapper.createObjectNode()
        );
    }

    private static void requireWidgetCount(int widgets) {
        if (widgets > DashboardTemplateLayout.MAX_PANELS) {
            throw new DashboardFailure(
                DashboardFailureCode.LIMIT_EXCEEDED,
                "Template expands beyond " +
                    DashboardTemplateLayout.MAX_PANELS +
                    " widgets; select fewer devices"
            );
        }
        if (widgets == 0) {
            throw new DashboardFailure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Select at least one compatible panel"
            );
        }
    }

    /**
     * Identifies the reviewed panels and bindings. The texts of the template are left out: they
     * follow the language of the request, which may change between the review and the creation.
     */
    String templateDigest(DashboardDefinition definition) {
        return digest(
            new DashboardDefinition(
                definition.schemaVersion(),
                definition.name(),
                null,
                definition.defaultContext(),
                definition.sections(),
                definition
                    .widgets()
                    .stream()
                    .map(widget ->
                        new Widget(
                            widget.id(),
                            widget.type(),
                            widget.typeVersion(),
                            null,
                            widget.binding(),
                            widget.query(),
                            widget.presentation(),
                            widget.navigation(),
                            widget.payload()
                        )
                    )
                    .toList(),
                definition.layouts(),
                definition.screens()
            )
        );
    }

    public String digest(DashboardDefinition definition) {
        try {
            byte[] body = mapper.writeValueAsBytes(canonical(mapper.valueToTree(definition)));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (JsonProcessingException | NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Cannot encode prepared template", failure);
        }
    }

    private JsonNode canonical(JsonNode value) {
        if (value.isObject()) {
            ObjectNode sorted = mapper.createObjectNode();
            var names = new ArrayList<String>();
            value.fieldNames().forEachRemaining(names::add);
            names
                .stream()
                .sorted()
                .forEach(name -> sorted.set(name, canonical(value.get(name))));
            return sorted;
        }
        if (value.isArray()) {
            var array = mapper.createArrayNode();
            value.forEach(item -> array.add(canonical(item)));
            return array;
        }
        return value;
    }
}
