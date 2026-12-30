package com.voltcanary.aiagent.devicegroup;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.LinkedHashMap;
import java.util.Map;

/** One pasted row. Values are data and are never interpreted as instructions. */
record DeviceGroupRow(
    int number,
    Map<String, String> values,
    boolean extraValues,
    boolean omitted
) {
    DeviceGroupRow {
        values = Map.copyOf(values);
    }

    @JsonIgnore
    String value(DeviceGroupColumn column) {
        return values.getOrDefault(column.wireValue(), "");
    }

    DeviceGroupRow with(DeviceGroupColumn column, String value) {
        var changed = new LinkedHashMap<>(values);
        changed.put(column.wireValue(), value);
        return new DeviceGroupRow(number, changed, extraValues, omitted);
    }

    DeviceGroupRow omitted(boolean value) {
        return new DeviceGroupRow(number, values, extraValues, value);
    }
}
