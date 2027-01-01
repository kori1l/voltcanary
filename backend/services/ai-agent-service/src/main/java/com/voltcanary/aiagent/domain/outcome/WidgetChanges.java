package com.voltcanary.aiagent.domain.outcome;

import java.util.List;
import java.util.Set;

/** Changes permitted for one widget. Creation and removal are exact and admit no field list. */
public record WidgetChanges(Kind kind, Set<WidgetField> fields, Set<String> settings) {
    public enum Kind {
        CREATE,
        EDIT,
        REMOVE,
    }

    private static final String SETTINGS_OBJECT = "presentation";

    public WidgetChanges {
        fields = Set.copyOf(fields);
        settings = Set.copyOf(settings);
        boolean detailed = !fields.isEmpty() || !settings.isEmpty();
        if (detailed != (kind == Kind.EDIT)) {
            throw new IllegalArgumentException(
                "Only an edit names changed fields, and it needs at least one"
            );
        }
    }

    public static WidgetChanges created() {
        return new WidgetChanges(Kind.CREATE, Set.of(), Set.of());
    }

    public static WidgetChanges removed() {
        return new WidgetChanges(Kind.REMOVE, Set.of(), Set.of());
    }

    public static WidgetChanges edited(Set<WidgetField> fields, Set<String> settings) {
        return new WidgetChanges(Kind.EDIT, fields, settings);
    }

    static List<String> settingPath(String key) {
        return List.of(SETTINGS_OBJECT, key);
    }

    boolean affectsLayout() {
        return kind != Kind.EDIT || fields.stream().anyMatch(WidgetField::isGeometry);
    }

    boolean permits(List<String> path) {
        return (
            fields
                .stream()
                .flatMap(field -> field.paths().stream())
                .anyMatch(allowed -> JsonDifferences.startsWith(path, allowed)) ||
            settings.stream().anyMatch(key -> JsonDifferences.startsWith(path, settingPath(key)))
        );
    }
}
