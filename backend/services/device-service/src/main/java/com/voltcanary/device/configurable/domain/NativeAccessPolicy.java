package com.voltcanary.device.configurable.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.vcl.VclException;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** One coherent grant: field and row scopes are never cross-multiplied across different grants. */
public record NativeAccessPolicy(
    Set<UUID> readFields,
    Set<UUID> writeFields,
    NativeRowScopeMode rowMode,
    Set<UUID> recordIds,
    Set<NativeAccessAction> actions
) {
    private static final int MAX_FIELD_IDS = 64;
    private static final int MAX_RECORD_IDS = 500;
    private static final int MIN_ACTIONS = 1;

    public NativeAccessPolicy {
        readFields = Set.copyOf(readFields);
        writeFields = Set.copyOf(writeFields);
        recordIds = Set.copyOf(recordIds);
        actions = Set.copyOf(actions);
        require(
            !readFields.isEmpty() &&
                readFields.size() <= MAX_FIELD_IDS &&
                readFields.containsAll(writeFields),
            "NATIVE_SCOPE_INVALID"
        );
        require(
            recordIds.size() <= MAX_RECORD_IDS &&
                rowMode != null &&
                (rowMode != NativeRowScopeMode.ALL || recordIds.isEmpty()),
            "NATIVE_SCOPE_INVALID"
        );
        require(actions.contains(NativeAccessAction.READ), "NATIVE_SCOPE_INVALID");
        require(
            !actions.contains(NativeAccessAction.INSERT) || rowMode == NativeRowScopeMode.ALL,
            "NATIVE_SCOPE_INVALID"
        );
        require(
            !(
                actions.contains(NativeAccessAction.INSERT) ||
                actions.contains(NativeAccessAction.UPDATE)
            ) || !writeFields.isEmpty(),
            "NATIVE_SCOPE_INVALID"
        );
    }

    public static NativeAccessPolicy parse(JsonNode value) {
        closed(value, Set.of("readFieldIds", "writeFieldIds", "rows", "actions"));
        var rows = value.path("rows");
        closed(rows, Set.of("mode", "recordIds"));
        require(rows.path("mode").isTextual(), "NATIVE_SCOPE_INVALID");
        var mode = NativeRowScopeMode.fromWire(rows.path("mode").textValue());
        var actions = value.path("actions");
        require(
            actions.isArray() &&
                actions.size() >= MIN_ACTIONS &&
                actions.size() <= NativeAccessAction.values().length,
            "NATIVE_SCOPE_INVALID"
        );
        var selected = new LinkedHashSet<NativeAccessAction>();
        for (var action : actions) {
            require(
                action.isTextual() && selected.add(NativeAccessAction.fromWire(action.textValue())),
                "NATIVE_SCOPE_INVALID"
            );
        }
        return new NativeAccessPolicy(
            ids(value.path("readFieldIds"), MAX_FIELD_IDS),
            ids(value.path("writeFieldIds"), MAX_FIELD_IDS),
            mode,
            ids(rows.path("recordIds"), MAX_RECORD_IDS),
            selected
        );
    }

    public void validate(NativeDataset dataset) {
        require(
            !actions.contains(NativeAccessAction.HISTORY) || dataset.schema().history(),
            "NATIVE_SCOPE_INVALID"
        );
        for (UUID id : readFields) {
            dataset.schema().field(id);
        }
        if (actions.contains(NativeAccessAction.INSERT)) {
            require(writeFields.containsAll(dataset.schema().keys()), "NATIVE_SCOPE_INVALID");
            for (var field : dataset.schema().fields()) {
                UUID id = UUID.fromString(field.path("id").asText());
                require(
                    dataset.schema().type(id).nullable() || writeFields.contains(id),
                    "NATIVE_SCOPE_INVALID"
                );
            }
        }
    }

    public boolean allRows() {
        return rowMode == NativeRowScopeMode.ALL;
    }

    public boolean permits(UUID record) {
        return allRows() || recordIds.contains(record);
    }

    public JsonNode json() {
        var output = JsonNodeFactory.instance.objectNode();
        var reads = output.putArray("readFieldIds");
        readFields
            .stream()
            .sorted()
            .forEach(id -> reads.add(id.toString()));
        var writes = output.putArray("writeFieldIds");
        writeFields
            .stream()
            .sorted()
            .forEach(id -> writes.add(id.toString()));
        var rows = output.putObject("rows").put("mode", rowMode.name()).putArray("recordIds");
        recordIds
            .stream()
            .sorted()
            .forEach(id -> rows.add(id.toString()));
        var operations = output.putArray("actions");
        actions.stream().map(Enum::name).sorted().forEach(operations::add);
        return output;
    }

    private static Set<UUID> ids(JsonNode values, int limit) {
        require(values.isArray() && values.size() <= limit, "NATIVE_SCOPE_INVALID");
        var result = new LinkedHashSet<UUID>();
        for (var value : values) {
            try {
                require(value.isTextual(), "NATIVE_SCOPE_INVALID");
                UUID id = UUID.fromString(value.textValue());
                require(
                    id.toString().equals(value.textValue()) && result.add(id),
                    "NATIVE_SCOPE_INVALID"
                );
            } catch (IllegalArgumentException invalid) {
                throw new VclException("NATIVE_SCOPE_INVALID", "");
            }
        }
        return Set.copyOf(result);
    }

    private static void closed(JsonNode value, Set<String> fields) {
        require(
            value != null &&
                value.isObject() &&
                value.size() == fields.size() &&
                fields.stream().allMatch(value::has),
            "NATIVE_SCOPE_INVALID"
        );
    }

    private static void require(boolean condition, String code) {
        if (!condition) {
            throw new VclException(code, "");
        }
    }
}
