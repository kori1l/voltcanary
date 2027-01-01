package com.voltcanary.aiagent.devicegroup;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;

/** Validates rows against the current catalogue, each other and the owner's registry. */
final class DeviceGroupCheck {

    private static final int MAX_TEXT_CHARACTERS = 255;
    private static final Pattern EXTERNAL_ID = Pattern.compile("[A-Za-z0-9._:-]{1,128}");
    private static final Pattern SECRET_IN_ADDRESS = Pattern.compile(
        "://[^/\\s]*@|[?&][^=&]*(?:token|key|secret|password|signature)[^=&]*=",
        Pattern.CASE_INSENSITIVE
    );
    private static final List<DeviceGroupColumn> TEXT_COLUMNS = List.of(
        DeviceGroupColumn.NAME,
        DeviceGroupColumn.MANUFACTURER,
        DeviceGroupColumn.MODEL
    );

    record Checked(DeviceGroupRow row, String type, List<DeviceGroupIssue> issues) {
        boolean ready() {
            return !row.omitted() && issues.isEmpty();
        }
    }

    private final Set<String> catalogue;
    private final BiPredicate<String, String> registered;

    /** @param registered whether the account already has an active device with this name and type */
    DeviceGroupCheck(Set<String> catalogue, BiPredicate<String, String> registered) {
        this.catalogue = Set.copyOf(catalogue);
        this.registered = registered;
    }

    List<Checked> check(DeviceGroupDraft draft) {
        var identities = new HashSet<List<String>>();
        var result = new ArrayList<Checked>();
        for (var row : draft.rows()) {
            if (row.omitted()) {
                result.add(new Checked(row, null, List.of()));
                continue;
            }
            var issues = new ArrayList<DeviceGroupIssue>();
            String type = type(draft, row, issues);
            text(row, issues);
            source(row, issues);
            if (!identities.add(identity(row, type))) {
                issues.add(DeviceGroupIssue.DUPLICATE_ROW);
            }
            if (issues.isEmpty() && registered.test(row.value(DeviceGroupColumn.NAME), type)) {
                issues.add(DeviceGroupIssue.EXISTING_DEVICE);
            }
            result.add(new Checked(row, type, List.copyOf(issues)));
        }
        return List.copyOf(result);
    }

    Optional<String> catalogueType(DeviceGroupDraft draft, String supplied) {
        String mapped = draft.typeNames().getOrDefault(key(supplied), supplied);
        return catalogue
            .stream()
            .filter(code -> code.equalsIgnoreCase(mapped))
            .findFirst();
    }

    static String key(String text) {
        return text.strip().toLowerCase(Locale.ROOT);
    }

    /** Ordinary device fields plus the reviewed source, ready for the owner APIs. */
    static Map<String, Object> parameters(Checked checked) {
        var row = checked.row();
        var result = new LinkedHashMap<String, Object>();
        result.put("name", row.value(DeviceGroupColumn.NAME));
        result.put("type", checked.type());
        for (var column : List.of(DeviceGroupColumn.MANUFACTURER, DeviceGroupColumn.MODEL)) {
            if (!row.value(column).isEmpty()) {
                result.put(column.wireValue(), row.value(column));
            }
        }
        DeviceGroupProtocol.parse(row.value(DeviceGroupColumn.PROTOCOL)).ifPresent(protocol ->
            result.put(
                "source",
                Map.of(
                    "sourceType",
                    protocol.sourceType(),
                    "protocol",
                    protocol.name(),
                    "externalId",
                    row.value(DeviceGroupColumn.EXTERNAL_ID),
                    "adapterConfig",
                    protocol.connector(row.value(DeviceGroupColumn.ENDPOINT))
                )
            )
        );
        return Map.copyOf(result);
    }

    private String type(DeviceGroupDraft draft, DeviceGroupRow row, List<DeviceGroupIssue> issues) {
        String supplied = row.value(DeviceGroupColumn.TYPE);
        if (supplied.isEmpty() && draft.defaultType() != null) {
            supplied = draft.defaultType();
        }
        if (supplied.isEmpty()) {
            issues.add(DeviceGroupIssue.MISSING_TYPE);
            return null;
        }
        var type = catalogueType(draft, supplied);
        if (type.isEmpty()) {
            issues.add(DeviceGroupIssue.UNKNOWN_TYPE);
        }
        return type.orElse(null);
    }

    private static void text(DeviceGroupRow row, List<DeviceGroupIssue> issues) {
        if (row.extraValues()) {
            issues.add(DeviceGroupIssue.TOO_MANY_VALUES);
        }
        if (row.value(DeviceGroupColumn.NAME).isBlank()) {
            issues.add(DeviceGroupIssue.MISSING_NAME);
        }
        if (
            TEXT_COLUMNS.stream().anyMatch(
                column -> row.value(column).length() > MAX_TEXT_CHARACTERS
            )
        ) {
            issues.add(DeviceGroupIssue.VALUE_TOO_LONG);
        }
    }

    private static void source(DeviceGroupRow row, List<DeviceGroupIssue> issues) {
        String supplied = row.value(DeviceGroupColumn.PROTOCOL);
        String endpoint = row.value(DeviceGroupColumn.ENDPOINT);
        if (SECRET_IN_ADDRESS.matcher(endpoint).find()) {
            issues.add(DeviceGroupIssue.ENDPOINT_CONTAINS_SECRET);
            return;
        }
        if (supplied.isEmpty()) {
            if (!endpoint.isEmpty()) {
                issues.add(DeviceGroupIssue.MISSING_PROTOCOL);
            }
            return;
        }
        var protocol = DeviceGroupProtocol.parse(supplied);
        if (protocol.isEmpty()) {
            issues.add(DeviceGroupIssue.UNSUPPORTED_PROTOCOL);
            return;
        }
        String externalId = row.value(DeviceGroupColumn.EXTERNAL_ID);
        if (externalId.isEmpty()) {
            issues.add(DeviceGroupIssue.MISSING_EXTERNAL_ID);
        } else if (!EXTERNAL_ID.matcher(externalId).matches()) {
            issues.add(DeviceGroupIssue.INVALID_EXTERNAL_ID);
        }
        if (!protocol.get().requiresEndpoint()) {
            if (!endpoint.isEmpty()) {
                issues.add(DeviceGroupIssue.ENDPOINT_NOT_USED);
            }
            return;
        }
        if (endpoint.isEmpty()) {
            issues.add(DeviceGroupIssue.MISSING_ENDPOINT);
            return;
        }
        try {
            protocol.get().connector(endpoint);
        } catch (IllegalArgumentException invalid) {
            issues.add(DeviceGroupIssue.INVALID_ENDPOINT);
        }
    }

    /** The source ID is the identity when present. Otherwise name and type identify the row. */
    private static List<String> identity(DeviceGroupRow row, String type) {
        String externalId = row.value(DeviceGroupColumn.EXTERNAL_ID);
        return externalId.isEmpty()
            ? List.of(key(row.value(DeviceGroupColumn.NAME)), String.valueOf(type))
            : List.of(externalId);
    }
}
