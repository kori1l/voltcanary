package com.voltcanary.dashboard.port;

import java.util.List;
import java.util.UUID;

/** Authorized capabilities only; never raw source configuration or credentials. */
public interface TemplateDeviceCatalogue {
    record Metric(String name, String unit) {}

    record Source(UUID id, String sourceId) {}

    record Device(UUID id, String name, String type, List<Metric> metrics, List<Source> sources) {
        /** The device reports the metric in exactly this unit. */
        public boolean offers(String metric, String unit) {
            return metrics
                .stream()
                .anyMatch(item -> item.name().equals(metric) && item.unit().equals(unit));
        }
    }

    Device read(String authorization, UUID id);
}
