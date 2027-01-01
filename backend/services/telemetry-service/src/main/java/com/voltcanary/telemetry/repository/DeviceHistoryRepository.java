package com.voltcanary.telemetry.repository;

import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Removes everything this service stores for one device. Joins the caller's transaction. */
@Repository
@RequiredArgsConstructor
public class DeviceHistoryRepository {

    private final JdbcTemplate jdbc;

    public void delete(UUID device) {
        jdbc.update(
            "DELETE FROM cfg_observation WHERE binding_id IN (SELECT binding_id FROM cfg_observation_stream WHERE device_id=?)",
            device
        );
        jdbc.update("DELETE FROM cfg_observation_input WHERE device_id=?", device);
        jdbc.update(
            "DELETE FROM cfg_observation_schema WHERE binding_id IN (SELECT binding_id FROM cfg_observation_stream WHERE device_id=?)",
            device
        );
        jdbc.update("DELETE FROM cfg_observation_stream WHERE device_id=?", device);
        for (String table : List.of(
            "telemetry_quality_flags",
            "telemetry_readings",
            "telemetry.measurements",
            "telemetry.positions",
            "telemetry.vehicle_monitoring",
            "variable_measurement_lineage",
            "variable_series_catalog",
            "variable_processing_bundles"
        )) {
            jdbc.update("delete from " + table + " where device_id=?", device);
        }
        for (String table : List.of("telemetry_event_outbox", "variable_pending_events")) {
            jdbc.update("delete from " + table + " where payload_json like ?", "%" + device + "%");
        }
    }
}
