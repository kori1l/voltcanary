package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.business.dashboard.DashboardScopeMode;
import com.voltcanary.common.business.dashboard.WidgetDataKind;
import com.voltcanary.common.business.dashboard.WidgetSettingType;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.i18n.WidgetCatalogText;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Presentation and data capabilities shared by the editor, composition and AI catalogue. */
public final class WidgetCapabilities {

    private static final int MAX_SETTINGS = 32;
    private static final int MAX_FIELDS = 50;
    private static final int MAX_FIELD_KEY_CHARACTERS = 100;
    private static final String FIELD_KEY_REGEX =
        "^[A-Za-z][A-Za-z0-9_.]{0," + (MAX_FIELD_KEY_CHARACTERS - 1) + "}$";
    private static final java.util.regex.Pattern FIELD_KEY_PATTERN =
        java.util.regex.Pattern.compile(FIELD_KEY_REGEX);
    private static final int DESCRIPTOR_VERSION = 1;
    private static final int SINGLE_DEVICE_BINDING = 1;
    private static final int MAX_SERIES_DEVICES = 8;
    private static final int MAX_BOUND_DEVICES = 20;
    private static final int MAX_STATE_LABEL_CHARACTERS = 80;

    public record Choice(String value, String label, String labelKey) {
        public Choice(String value, String label) {
            this(value, label, null);
        }

        private Choice(String value, WidgetCatalogText label) {
            this(value, label.invariantText(), label.key());
        }
    }

    public record Setting(
        String key,
        @com.fasterxml.jackson.databind.annotation.JsonDeserialize(
            using = com.voltcanary.common.web.WidgetSettingTypeJsonDeserializer.class
        )
        WidgetSettingType type,
        WidgetSettingSection section,
        String group,
        String label,
        Object defaultValue,
        List<Choice> choices,
        Integer maxLength,
        String labelKey,
        String groupKey
    ) {
        public Setting {
            java.util.Objects.requireNonNull(type, "Setting type is required");
            java.util.Objects.requireNonNull(section, "Setting section is required");
        }

        public Setting(
            String key,
            WidgetSettingType type,
            WidgetSettingSection section,
            String group,
            String label,
            Object defaultValue,
            List<Choice> choices,
            Integer maxLength
        ) {
            this(key, type, section, group, label, defaultValue, choices, maxLength, null, null);
        }

        private Setting(
            String key,
            WidgetSettingType type,
            WidgetSettingSection section,
            WidgetCatalogText group,
            WidgetCatalogText label,
            Object defaultValue,
            List<Choice> choices,
            Integer maxLength
        ) {
            this(
                key,
                type,
                section,
                group.invariantText(),
                label.invariantText(),
                defaultValue,
                choices,
                maxLength,
                label.key(),
                group.key()
            );
        }
    }

    public record Binding(
        List<DashboardScopeMode> modes,
        int maxDevices,
        boolean sourceRequired,
        boolean metricRequired
    ) {}

    public record Descriptor(
        int version,
        @com.fasterxml.jackson.databind.annotation.JsonDeserialize(
            using = com.voltcanary.common.web.WidgetDataKindJsonDeserializer.class
        )
        WidgetDataKind dataKind,
        List<CapabilityValueType> valueTypes,
        Binding binding,
        List<String> visualizations,
        Map<String, List<CapabilityValueType>> visualizationValueTypes,
        List<Setting> settings
    ) {
        public Descriptor {
            java.util.Objects.requireNonNull(dataKind, "Widget data kind is required");
        }

        @com.fasterxml.jackson.annotation.JsonProperty("settingsSchema")
        public Map<String, Object> settingsSchema() {
            var properties = new LinkedHashMap<String, Object>();
            for (var setting : settings) properties.put(setting.key(), settingSchema(setting));
            // Historical null extension keys are ignored by the existing strict validator.
            return Map.of(
                "type",
                "object",
                "maxProperties",
                MAX_SETTINGS,
                "properties",
                properties,
                "additionalProperties",
                Map.of("type", "null")
            );
        }
    }

    private WidgetCapabilities() {}

    private static Map<String, Object> settingSchema(Setting setting) {
        var schema = new LinkedHashMap<String, Object>();
        schema.put("description", setting.label());
        schema.put(
            "type",
            List.of(
                switch (setting.type()) {
                    case BOOLEAN, AUTO_BOOLEAN -> "boolean";
                    case FIELD_SET -> "array";
                    case TEXT, SELECT -> "string";
                },
                "null"
            )
        );
        schema.put("default", setting.defaultValue());
        if (setting.type() == WidgetSettingType.SELECT) {
            var choices = new ArrayList<Object>(
                setting.choices().stream().map(Choice::value).toList()
            );
            choices.add(null);
            schema.put("enum", choices);
        }
        if (setting.type() == WidgetSettingType.TEXT) schema.put("maxLength", setting.maxLength());
        if (setting.type() == WidgetSettingType.FIELD_SET) {
            schema.put("maxItems", MAX_FIELDS);
            schema.put(
                "items",
                Map.of(
                    "type",
                    "string",
                    "maxLength",
                    setting.maxLength(),
                    "pattern",
                    FIELD_KEY_REGEX
                )
            );
        }
        return schema;
    }

    public static String description(String type) {
        return switch (type) {
            case "vehicle-value" -> "Latest recorded vehicle field: numeric value, boolean state or text; not historical trends.";
            case "vehicle-timeline" -> "Recorded vehicle field history. Line charts support numbers and booleans; lists also support text observations.";
            case "vehicle-map" -> "Vehicle GPS coordinates, movement trail and map. Controls, journey details, stale-data notices and tooltip fields are separate settings.";
            case "fleet-count" -> "Registered fleet counts and device freshness at the current snapshot.";
            case "latest-value" -> "Latest registered numeric metric measurement for one device, with optional compact presentation.";
            case "time-series" -> "Numeric measurement trends over a time interval, with raw, average, minimum or maximum series.";
            case "metric-summary" -> "Numeric measurement statistics over an interval, including minimum, maximum, mean and percentile.";
            case "incident-list" -> "Recorded incidents and their timestamps; snapshot or incident creation interval.";
            case "maintenance-agenda" -> "Scheduled maintenance in an explicit interval, with optional alert and analytics exclusion columns.";
            case "risk-list" -> "Recorded risk evidence; does not generate new predictions.";
            case "quality-and-freshness" -> "Measurement quality, age and freshness evidence at snapshot and interval.";
            case "location-matrix" -> "Location evidence within the current account, with time basis per column.";
            case "prediction-evidence" -> "Recorded failure predictions, sortable by recency or risk, with optional model and calculation time.";
            case "context-note" -> "Operator-provided text context; does not represent measured telemetry.";
            case "energy-period" -> "Energy consumption, coverage and supported period comparison over an interval.";
            case "peak-and-ranking" -> "Energy and recorded equipment peak ranking over an interval.";
            case "estimated-cost" -> "Estimated energy cost over an interval; not a billing receipt.";
            case "uptime-or-cycle" -> "Confirmed operational periods and cycle evidence, with optional compact operations summary.";
            default -> "No registered capability description; consult the widget support status.";
        };
    }

    private static WidgetDataKind dataKind(String type, boolean vehicle, boolean metric) {
        if (vehicle) return WidgetDataKind.RECORDED_VEHICLE_FIELD;
        if (metric) return WidgetDataKind.REGISTERED_NUMERIC_METRIC;
        return type.equals("context-note")
            ? WidgetDataKind.OPERATOR_TEXT
            : WidgetDataKind.DOMAIN_EVIDENCE;
    }

    private static List<CapabilityValueType> values(WidgetDataKind kind) {
        return switch (kind) {
            case RECORDED_VEHICLE_FIELD -> List.of(
                CapabilityValueType.NUMBER,
                CapabilityValueType.BOOLEAN,
                CapabilityValueType.STRING
            );
            case REGISTERED_NUMERIC_METRIC -> List.of(CapabilityValueType.NUMBER);
            case OPERATOR_TEXT -> List.of(CapabilityValueType.STRING);
            case DOMAIN_EVIDENCE -> List.of(CapabilityValueType.DOMAIN_FACTS);
        };
    }

    private static int maxDevices(String type) {
        return switch (type) {
            case "vehicle-value", "vehicle-timeline", "latest-value" -> SINGLE_DEVICE_BINDING;
            case "time-series" -> MAX_SERIES_DEVICES;
            default -> MAX_BOUND_DEVICES;
        };
    }

    public static Descriptor forType(String type) {
        boolean vehicle = List.of("vehicle-map", "vehicle-value", "vehicle-timeline").contains(
            type
        );
        boolean metric = List.of("latest-value", "time-series", "metric-summary").contains(type);
        WidgetDataKind dataKind = dataKind(type, vehicle, metric);
        List<CapabilityValueType> values = type.equals("vehicle-map")
            ? List.of(CapabilityValueType.COORDINATES)
            : values(dataKind);
        Binding binding = new Binding(
            vehicle || metric
                ? List.of(DashboardScopeMode.FIXED)
                : List.of(DashboardScopeMode.values()),
            maxDevices(type),
            vehicle,
            metric
        );
        var settings = new ArrayList<Setting>();
        settings.add(
            flag(
                "showTitle",
                WidgetSettingSection.GENERAL,
                WidgetCatalogText.GROUP_HEADER,
                WidgetCatalogText.LABEL_SHOW_TITLE,
                false
            )
        );
        settings.add(
            flag(
                "showDetails",
                WidgetSettingSection.GENERAL,
                WidgetCatalogText.GROUP_EVIDENCE_DETAILS,
                WidgetCatalogText.LABEL_SHOW_DETAILS,
                false
            )
        );
        if (
            List.of(
                "time-series",
                "fleet-count",
                "quality-and-freshness",
                "energy-period",
                "vehicle-value",
                "latest-value",
                "uptime-or-cycle"
            ).contains(type)
        ) {
            settings.add(
                flag(
                    "showLegend",
                    WidgetSettingSection.APPEARANCE,
                    WidgetCatalogText.GROUP_LABELS_AND_LEGEND,
                    WidgetCatalogText.LABEL_SHOW_LEGEND,
                    false
                )
            );
        }
        if (
            List.of(
                "time-series",
                "fleet-count",
                "quality-and-freshness",
                "energy-period"
            ).contains(type)
        ) settings.add(
            flag(
                "showAxes",
                WidgetSettingSection.APPEARANCE,
                WidgetCatalogText.GROUP_CHART,
                WidgetCatalogText.LABEL_SHOW_AXES,
                true
            )
        );
        if (
            List.of(
                "fleet-count",
                "quality-and-freshness",
                "latest-value",
                "metric-summary",
                "energy-period",
                "peak-and-ranking",
                "estimated-cost",
                "uptime-or-cycle"
            ).contains(type)
        ) {
            settings.add(
                flag(
                    "showCalculation",
                    WidgetSettingSection.APPEARANCE,
                    WidgetCatalogText.GROUP_EXPLANATIONS,
                    WidgetCatalogText.LABEL_SHOW_CALCULATION,
                    false
                )
            );
        }
        if (List.of("energy-period", "metric-summary").contains(type)) settings.add(
            flag(
                "showComparison",
                WidgetSettingSection.APPEARANCE,
                WidgetCatalogText.GROUP_COMPARISON,
                WidgetCatalogText.LABEL_SHOW_COMPARISON,
                false
            )
        );
        if (List.of("vehicle-value", "latest-value", "metric-summary").contains(type)) {
            settings.add(
                new Setting(
                    "compact",
                    WidgetSettingType.AUTO_BOOLEAN,
                    WidgetSettingSection.APPEARANCE,
                    WidgetCatalogText.GROUP_VALUE_CARD,
                    WidgetCatalogText.LABEL_COMPACT,
                    null,
                    List.of(
                        new Choice("auto", WidgetCatalogText.CHOICE_COMPACT_AUTO),
                        new Choice("true", WidgetCatalogText.CHOICE_COMPACT_TRUE),
                        new Choice("false", WidgetCatalogText.CHOICE_COMPACT_FALSE)
                    ),
                    null
                )
            );
        }
        if (type.equals("vehicle-map")) {
            settings.add(
                flag(
                    "follow",
                    WidgetSettingSection.APPEARANCE,
                    WidgetCatalogText.GROUP_MAP,
                    WidgetCatalogText.LABEL_FOLLOW,
                    true
                )
            );
            settings.add(
                flag(
                    "showMapDetails",
                    WidgetSettingSection.APPEARANCE,
                    WidgetCatalogText.GROUP_MAP,
                    WidgetCatalogText.LABEL_SHOW_MAP_DETAILS,
                    true
                )
            );
            settings.add(
                flag(
                    "showMapNotices",
                    WidgetSettingSection.APPEARANCE,
                    WidgetCatalogText.GROUP_MAP,
                    WidgetCatalogText.LABEL_SHOW_MAP_NOTICES,
                    true
                )
            );
            settings.add(
                new Setting(
                    "mapFields",
                    WidgetSettingType.FIELD_SET,
                    WidgetSettingSection.APPEARANCE,
                    WidgetCatalogText.GROUP_MAP_TOOLTIP_FIELDS,
                    WidgetCatalogText.LABEL_MAP_FIELDS,
                    null,
                    List.of(),
                    MAX_FIELD_KEY_CHARACTERS
                )
            );
        }
        if (List.of("vehicle-value", "vehicle-timeline").contains(type)) {
            settings.add(
                text(
                    "trueLabel",
                    WidgetCatalogText.GROUP_STATE_LABELS,
                    WidgetCatalogText.LABEL_TRUE_LABEL,
                    MAX_STATE_LABEL_CHARACTERS
                )
            );
            settings.add(
                text(
                    "falseLabel",
                    WidgetCatalogText.GROUP_STATE_LABELS,
                    WidgetCatalogText.LABEL_FALSE_LABEL,
                    MAX_STATE_LABEL_CHARACTERS
                )
            );
        }
        if (List.of("risk-list", "incident-list", "maintenance-agenda").contains(type)) {
            settings.add(
                flag(
                    "showRecordTime",
                    WidgetSettingSection.APPEARANCE,
                    WidgetCatalogText.GROUP_RECORD_DETAILS,
                    WidgetCatalogText.LABEL_SHOW_RECORD_TIME,
                    true
                )
            );
        }
        if (type.equals("maintenance-agenda")) {
            settings.add(
                flag(
                    "showMaintenanceFlags",
                    WidgetSettingSection.APPEARANCE,
                    WidgetCatalogText.GROUP_RECORD_DETAILS,
                    WidgetCatalogText.LABEL_SHOW_MAINTENANCE_FLAGS,
                    true
                )
            );
        }
        if (type.equals("uptime-or-cycle")) {
            settings.add(
                flag(
                    "compactOperations",
                    WidgetSettingSection.APPEARANCE,
                    WidgetCatalogText.GROUP_SUMMARY,
                    WidgetCatalogText.LABEL_COMPACT_OPERATIONS,
                    false
                )
            );
        }
        if (type.equals("prediction-evidence")) {
            settings.add(
                new Setting(
                    "predictionSort",
                    WidgetSettingType.SELECT,
                    WidgetSettingSection.APPEARANCE,
                    WidgetCatalogText.GROUP_PREDICTION_DETAILS,
                    WidgetCatalogText.LABEL_PREDICTION_SORT,
                    "RECENT",
                    List.of(
                        new Choice("RECENT", WidgetCatalogText.CHOICE_PREDICTION_SORT_RECENT),
                        new Choice("RISK_DESC", WidgetCatalogText.CHOICE_PREDICTION_SORT_RISK_DESC)
                    ),
                    null
                )
            );
            settings.add(
                flag(
                    "showPredictionModel",
                    WidgetSettingSection.APPEARANCE,
                    WidgetCatalogText.GROUP_PREDICTION_DETAILS,
                    WidgetCatalogText.LABEL_SHOW_PREDICTION_MODEL,
                    false
                )
            );
            settings.add(
                flag(
                    "showPredictionTime",
                    WidgetSettingSection.APPEARANCE,
                    WidgetCatalogText.GROUP_PREDICTION_DETAILS,
                    WidgetCatalogText.LABEL_SHOW_PREDICTION_TIME,
                    false
                )
            );
        }
        var visualTypes = new LinkedHashMap<String, List<CapabilityValueType>>();
        for (String view : VisualizationCompatibility.choices(type)) {
            visualTypes.put(
                view,
                type.equals("vehicle-timeline") && view.equals("line")
                    ? List.of(CapabilityValueType.NUMBER, CapabilityValueType.BOOLEAN)
                    : values
            );
        }
        return new Descriptor(
            DESCRIPTOR_VERSION,
            dataKind,
            values,
            binding,
            VisualizationCompatibility.choices(type),
            Map.copyOf(visualTypes),
            List.copyOf(settings)
        );
    }

    /** Strict for new settings objects; saved legacy presentation retains unknown historical fields. */
    public static void validate(String type, JsonNode settings, boolean strict) {
        if (settings == null || settings.isNull()) return;
        if (!settings.isObject() || settings.size() > MAX_SETTINGS) throw invalid(
            "settings",
            "Settings must be a bounded object"
        );
        var known = forType(type).settings();
        settings.fields().forEachRemaining(entry -> {
            var setting = known
                .stream()
                .filter(item -> item.key().equals(entry.getKey()))
                .findFirst();
            if (setting.isEmpty()) {
                if (strict && !entry.getValue().isNull()) throw invalid(
                    entry.getKey(),
                    "Setting is not supported by this widget"
                );
                return;
            }
            JsonNode value = entry.getValue();
            if (value.isNull()) return;
            boolean valid = switch (setting.get().type()) {
                case BOOLEAN, AUTO_BOOLEAN -> value.isBoolean();
                case TEXT -> value.isTextual() &&
                    value.asText().length() <= setting.get().maxLength();
                case SELECT -> value.isTextual() &&
                    setting
                        .get()
                        .choices()
                        .stream()
                        .anyMatch(choice -> choice.value().equals(value.asText()));
                case FIELD_SET -> value.isArray() &&
                    value.size() <= MAX_FIELDS &&
                    java.util.stream.StreamSupport.stream(value.spliterator(), false).allMatch(
                        field ->
                            field.isTextual() &&
                            field.asText().length() <= setting.get().maxLength() &&
                            FIELD_KEY_PATTERN.matcher(field.asText()).matches()
                    );
            };
            if (!valid) throw invalid(
                entry.getKey(),
                "Setting value does not match the widget capability"
            );
        });
    }

    private static Setting flag(
        String key,
        WidgetSettingSection section,
        WidgetCatalogText group,
        WidgetCatalogText label,
        boolean fallback
    ) {
        return new Setting(
            key,
            WidgetSettingType.BOOLEAN,
            section,
            group,
            label,
            fallback,
            List.of(),
            null
        );
    }

    private static Setting text(
        String key,
        WidgetCatalogText group,
        WidgetCatalogText label,
        int length
    ) {
        return new Setting(
            key,
            WidgetSettingType.TEXT,
            WidgetSettingSection.APPEARANCE,
            group,
            label,
            "",
            List.of(),
            length
        );
    }

    private static DashboardFailure invalid(String key, String message) {
        return new DashboardFailure(
            DashboardFailureCode.VALIDATION_ERROR,
            message,
            "settings." + key
        );
    }
}
