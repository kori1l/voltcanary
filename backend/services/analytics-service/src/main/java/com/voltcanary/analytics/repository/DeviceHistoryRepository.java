package com.voltcanary.analytics.repository;

import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Everything analytics stores for one device or one of its data sources. */
@Repository
@RequiredArgsConstructor
public class DeviceHistoryRepository {

    private static final List<String> DEVICE_TABLES = List.of(
        "device_baselines",
        "feature_sets",
        "anomalies",
        "risk_scores",
        "prediction_results",
        "recommendations",
        "analytics_jobs",
        "maintenance_windows_read_model",
        "maintenance_outcomes_read_model",
        "ml_settings"
    );

    private final JdbcTemplate jdbc;

    public void deleteSource(UUID source) {
        jdbc.update("delete from variable_rule_evaluations where source_id=?", source);
        jdbc.update("delete from variable_rule_state where source_id=?", source);
    }

    public void cancelOpenJobs(UUID device) {
        jdbc.update(
            "update analytics_jobs set status='CANCELLED',active_key=null,completed_at=CURRENT_TIMESTAMP,locked_at=null,locked_by=null where device_id=? and status in ('PENDING','RUNNING')",
            device
        );
    }

    /** Datasets and feature snapshots keep their rows, so their device cannot be purged. */
    public boolean usedByDatasets(UUID device) {
        return (
            count("select count(*) from ml_canonical_metric_rows where device_id=?", device) > 0 ||
            count("select count(*) from ml_feature_rows where device_id=?", device) > 0 ||
            count(
                "select count(*) from ml_imported_metric_rows where matched_device_id=?",
                device
            ) > 0
        );
    }

    private long count(String sql, UUID device) {
        return jdbc.queryForObject(sql, Long.class, device);
    }

    public void deleteDevice(UUID device) {
        for (String table : DEVICE_TABLES) {
            jdbc.update("delete from " + table + " where device_id=?", device);
        }
        jdbc.update(
            "delete from ml_label_audit where label_id in (select id from ml_labels where device_id=?)",
            device
        );
        jdbc.update("delete from ml_labels where device_id=?", device);
        jdbc.update(
            "delete from ml_deployment_audit_events where policy_id in (select id from ml_deployment_policies where device_id=?)",
            device
        );
        jdbc.update("delete from ml_deployment_policies where device_id=?", device);
        jdbc.update("delete from ml_external_device_mappings where matched_device_id=?", device);
        jdbc.update(
            "delete from analytics_event_outbox where payload_json like ?",
            "%" + device + "%"
        );
    }
}
