package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.voltcanary.common.business.dashboard.DashboardScopeMode;
import com.voltcanary.common.business.dashboard.WidgetDataKind;
import com.voltcanary.common.business.dashboard.WidgetSettingType;
import com.voltcanary.common.web.WidgetDataKindJsonDeserializer;
import com.voltcanary.common.web.WidgetSettingTypeJsonDeserializer;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.i18n.WidgetCatalogText;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.StreamSupport;

/** Presentation and data capabilities shared by the editor, composition and AI catalogue. */
public final class WidgetCapabilities {

    private static final int MAX_SETTINGS = 32;
    private static final int MAX_FIELDS = 50;
    private static final String FIELD_KEY_REGEX =
        "^[A-Za-z][A-Za-z0-9_.]{0," + (WidgetSettingCatalog.MAX_FIELD_KEY_CHARACTERS - 1) + "}$";
    private static final Pattern FIELD_KEY_PATTERN = Pattern.compile(FIELD_KEY_REGEX);
    private static final int DESCRIPTOR_VERSION = 1;
    private static final int SINGLE_DEVICE_BINDING = 1;
    private static final int MAX_SERIES_DEVICES = 8;
    private static final int MAX_BOUND_DEVICES = 20;

    public record Choice(String value, String label, String labelKey) {
        public Choice(String value, String label) {
            this(value, label, null);
        }

        Choice(String value, WidgetCatalogText label) {
            this(value, label.invariantText(), label.key());
        }
    }

    public record Setting(
        String key,
        @JsonDeserialize(using = WidgetSettingTypeJsonDeserializer.class) WidgetSettingType type,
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
            Objects.requireNonNull(type, "Setting type is required");
            Objects.requireNonNull(section, "Setting section is required");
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

        Setting(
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
        @JsonDeserialize(using = WidgetDataKindJsonDeserializer.class) WidgetDataKind dataKind,
        List<CapabilityValueType> valueTypes,
        Binding binding,
        List<String> visualizations,
        Map<String, List<CapabilityValueType>> visualizationValueTypes,
        List<Setting> settings
    ) {
        public Descriptor {
            Objects.requireNonNull(dataKind, "Widget data kind is required");
        }

        @JsonProperty("settingsSchema")
        public Map<String, Object> settingsSchema() {
            var properties = new LinkedHashMap<String, Object>();
            for (var setting : settings) {
                properties.put(setting.key(), settingSchema(setting));
            }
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
        if (setting.type() == WidgetSettingType.TEXT) {
            schema.put("maxLength", setting.maxLength());
        }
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
        return switch (WidgetType.of(type)) {
            case VEHICLE_VALUE -> "Latest recorded vehicle field: numeric value, boolean state or text; not historical trends.";
            case VEHICLE_TIMELINE -> "Recorded vehicle field history. Line charts support numbers and booleans; lists also support text observations.";
            case VEHICLE_MAP -> "Vehicle GPS coordinates, movement trail and map. Controls, journey details, stale-data notices and tooltip fields are separate settings.";
            case FLEET_COUNT -> "Registered fleet counts and device freshness at the current snapshot.";
            case LATEST_VALUE -> "Latest registered numeric metric measurement for one device, with optional compact presentation.";
            case TIME_SERIES -> "Numeric measurement trends over a time interval, with raw, average, minimum or maximum series.";
            case METRIC_SUMMARY -> "Numeric measurement statistics over an interval, including minimum, maximum, mean and percentile.";
            case INCIDENT_LIST -> "Recorded incidents and their timestamps; snapshot or incident creation interval.";
            case MAINTENANCE_AGENDA -> "Scheduled maintenance in an explicit interval, with optional alert and analytics exclusion columns.";
            case RISK_LIST -> "Recorded risk evidence; does not generate new predictions.";
            case QUALITY_AND_FRESHNESS -> "Measurement quality, age and freshness evidence at snapshot and interval.";
            case LOCATION_MATRIX -> "Location evidence within the current account, with time basis per column.";
            case PREDICTION_EVIDENCE -> "Recorded failure predictions, sortable by recency or risk, with optional model and calculation time.";
            case CONTEXT_NOTE -> "Operator-provided text context; does not represent measured telemetry.";
            case ENERGY_PERIOD -> "Energy consumption, coverage and supported period comparison over an interval.";
            case PEAK_AND_RANKING -> "Energy and recorded equipment peak ranking over an interval.";
            case ESTIMATED_COST -> "Estimated energy cost over an interval; not a billing receipt.";
            case UPTIME_OR_CYCLE -> "Confirmed operational periods and cycle evidence, with optional compact operations summary.";
            default -> "No registered capability description; consult the widget support status.";
        };
    }

    private static WidgetDataKind dataKind(WidgetType type) {
        if (type.showsPositions()) {
            return WidgetDataKind.RECORDED_VEHICLE_FIELD;
        }
        if (type.showsRegisteredMetric()) {
            return WidgetDataKind.REGISTERED_NUMERIC_METRIC;
        }
        return type == WidgetType.CONTEXT_NOTE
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

    private static int maxDevices(WidgetType type) {
        return switch (type) {
            case VEHICLE_VALUE, VEHICLE_TIMELINE, LATEST_VALUE -> SINGLE_DEVICE_BINDING;
            case TIME_SERIES -> MAX_SERIES_DEVICES;
            default -> MAX_BOUND_DEVICES;
        };
    }

    public static Descriptor forType(String wireType) {
        WidgetType type = WidgetType.of(wireType);
        WidgetDataKind dataKind = dataKind(type);
        List<CapabilityValueType> values =
            type == WidgetType.VEHICLE_MAP
                ? List.of(CapabilityValueType.COORDINATES)
                : values(dataKind);
        var visualTypes = new LinkedHashMap<String, List<CapabilityValueType>>();
        for (var view : VisualizationCompatibility.choices(type)) {
            visualTypes.put(view.wireValue(), values(type, view, values));
        }
        return new Descriptor(
            DESCRIPTOR_VERSION,
            dataKind,
            values,
            binding(type),
            VisualizationCompatibility.choices(wireType),
            Map.copyOf(visualTypes),
            WidgetSettingCatalog.settings(type)
        );
    }

    private static Binding binding(WidgetType type) {
        boolean position = type.showsPositions();
        boolean metric = type.showsRegisteredMetric();
        return new Binding(
            position || metric
                ? List.of(DashboardScopeMode.FIXED)
                : List.of(DashboardScopeMode.values()),
            maxDevices(type),
            position,
            metric
        );
    }

    /** A line chart has no axis for the text observations of a timeline. */
    private static List<CapabilityValueType> values(
        WidgetType type,
        WidgetVisualization view,
        List<CapabilityValueType> values
    ) {
        return type == WidgetType.VEHICLE_TIMELINE && view == WidgetVisualization.LINE
            ? List.of(CapabilityValueType.NUMBER, CapabilityValueType.BOOLEAN)
            : values;
    }

    /** Strict for new settings objects; saved legacy presentation retains unknown historical fields. */
    public static void validate(String type, JsonNode settings, boolean strict) {
        if (settings == null || settings.isNull()) {
            return;
        }
        if (!settings.isObject() || settings.size() > MAX_SETTINGS) {
            throw invalid("settings", "Settings must be a bounded object");
        }
        var known = forType(type).settings();
        settings.fields().forEachRemaining(entry -> {
            var setting = known
                .stream()
                .filter(item -> item.key().equals(entry.getKey()))
                .findFirst();
            if (setting.isEmpty()) {
                if (strict && !entry.getValue().isNull()) {
                    throw invalid(entry.getKey(), "Setting is not supported by this widget");
                }
                return;
            }
            JsonNode value = entry.getValue();
            if (value.isNull()) {
                return;
            }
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
                    StreamSupport.stream(value.spliterator(), false).allMatch(
                        field ->
                            field.isTextual() &&
                            field.asText().length() <= setting.get().maxLength() &&
                            FIELD_KEY_PATTERN.matcher(field.asText()).matches()
                    );
            };
            if (!valid) {
                throw invalid(entry.getKey(), "Setting value does not match the widget capability");
            }
        });
    }

    private static DashboardFailure invalid(String key, String message) {
        return new DashboardFailure(
            DashboardFailureCode.VALIDATION_ERROR,
            message,
            "settings." + key
        );
    }
}
