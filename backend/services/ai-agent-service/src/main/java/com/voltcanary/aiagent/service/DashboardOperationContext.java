package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.json.StableOrder;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Remove duplicate legacy catalogues before applying the unchanged input budget. */
final class DashboardOperationContext {

    private DashboardOperationContext() {}

    static void compact(Map<String, Object> context) {
        context.remove("dashboardTemplates");
        if (context.get("dashboardDevices") instanceof List<?> devices) {
            context.put(
                "dashboardDevices",
                devices
                    .stream()
                    .map(item -> {
                        var device = new LinkedHashMap<String, Object>();
                        if (item instanceof Map<?, ?> value) {
                            StableOrder.of(value).forEach((key, field) -> {
                                if (
                                    key instanceof String name &&
                                    !List.of("metrics", "fields").contains(name)
                                ) {
                                    device.put(name, field);
                                } else if (
                                    "metrics".equals(key) && field instanceof List<?> metrics
                                ) {
                                    device.put("hasMetrics", !metrics.isEmpty());
                                }
                            });
                        }
                        return device;
                    })
                    .toList()
            );
        }
    }
}
