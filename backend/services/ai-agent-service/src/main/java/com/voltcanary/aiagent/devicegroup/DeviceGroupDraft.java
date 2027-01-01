package com.voltcanary.aiagent.devicegroup;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The complete pasted list with the user's corrections. It is stored with every review revision. */
record DeviceGroupDraft(
    List<DeviceGroupRow> rows,
    Map<String, String> typeNames,
    String defaultType
) {
    record Edit(DeviceGroupEditKind kind, int row, DeviceGroupColumn column, String value) {}

    DeviceGroupDraft {
        rows = List.copyOf(rows);
        typeNames = Map.copyOf(typeNames);
    }

    DeviceGroupDraft types(Map<String, String> names, String fallback) {
        var merged = new HashMap<>(typeNames);
        merged.putAll(names);
        return new DeviceGroupDraft(rows, merged, fallback == null ? defaultType : fallback);
    }

    DeviceGroupDraft apply(List<Edit> edits) {
        var changed = new ArrayList<>(rows);
        for (var edit : edits) {
            int index = position(edit.row());
            var row = changed.get(index);
            changed.set(
                index,
                switch (edit.kind()) {
                    case SET -> row.with(edit.column(), edit.value());
                    case OMIT -> row.omitted(true);
                    case INCLUDE -> row.omitted(false);
                }
            );
        }
        return new DeviceGroupDraft(changed, typeNames, defaultType);
    }

    private int position(int number) {
        for (int index = 0; index < rows.size(); index++) {
            if (rows.get(index).number() == number) {
                return index;
            }
        }
        throw new IllegalArgumentException("Row " + number + " is not in the current device list");
    }
}
