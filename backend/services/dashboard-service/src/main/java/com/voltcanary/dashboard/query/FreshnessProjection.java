package com.voltcanary.dashboard.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.business.dashboard.DashboardFreshnessPolicy;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.dashboard.contract.QueryTypes.Config;
import com.voltcanary.dashboard.contract.QueryTypes.Frame;
import com.voltcanary.dashboard.domain.MeasurementFreshness;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.Device;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.ScopeSnapshot;
import java.time.Instant;

/** Age of the newest reading of every device, and the number of devices in each state. */
final class FreshnessProjection {

    private FreshnessProjection() {}

    static void write(
        ObjectNode result,
        Config config,
        Frame frame,
        ScopeSnapshot scope,
        JsonNode telemetry
    ) {
        ObjectNode counts = result.putObject("counts");
        long fresh = 0,
            stale = 0,
            unknown = 0,
            manual = 0,
            sparse = 0,
            active = 0;
        ArrayNode rows = result.putArray("freshness");
        for (Device device : scope.devices()) {
            if (device.registrationStatus() == DeviceStatus.ACTIVE) {
                active++;
            }
            Instant measured = null;
            for (JsonNode sample : telemetry.path("latest")) {
                if (
                    device.id().toString().equals(sample.path("deviceId").asText()) &&
                    sample.hasNonNull("measuredAt")
                ) {
                    Instant at = Instant.parse(sample.get("measuredAt").asText());
                    if (measured == null || at.isAfter(measured)) {
                        measured = at;
                    }
                }
            }
            DashboardFreshnessPolicy policy =
                config.freshnessPolicy() == null ? device.sourcePolicy() : config.freshnessPolicy();
            Long cadence =
                config.cadenceSeconds() == null ? device.cadenceSeconds() : config.cadenceSeconds();
            long threshold = MeasurementFreshness.thresholdSeconds(cadence);
            var state = MeasurementFreshness.classify(policy, measured, frame.asOf(), threshold);
            switch (state) {
                case MANUAL_IMPORT -> manual++;
                case SPARSE -> sparse++;
                case UNKNOWN -> unknown++;
                case FRESH -> fresh++;
                case STALE -> stale++;
            }
            ObjectNode row = rows
                .addObject()
                .put("deviceId", device.id().toString())
                .put("state", state.wireValue())
                .put("thresholdSeconds", threshold)
                .put("cadenceBasis", MeasurementFreshness.cadenceBasis(cadence).name())
                .put("meaning", MeasurementFreshness.EVIDENCE_MEANING);
            if (measured != null) {
                row.put("measuredAt", measured.toString());
            } else {
                row.putNull("measuredAt");
            }
        }
        counts
            .put("registered", scope.devices().size())
            .put("registrationActive", active)
            .put("fresh", fresh)
            .put("stale", stale)
            .put("unknown", unknown)
            .put("manualImport", manual)
            .put("sparse", sparse);
    }
}
