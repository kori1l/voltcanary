package com.voltcanary.alert.repository;

import com.voltcanary.alert.domain.AlertAnalyticsEventInboxStatus;
import com.voltcanary.common.events.alert.AlertRuleScopeType;
import com.voltcanary.common.web.JdbcDeviceFence;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** All rows of one device across the alert tables, and the fence that stops new ones. */
@Repository
public class DeviceHistoryRepository {

    private final JdbcTemplate jdbc;
    private final JdbcDeviceFence fence;

    public DeviceHistoryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        fence = new JdbcDeviceFence(jdbc);
    }

    public boolean writable(UUID device) {
        return fence.writable(device);
    }

    public void closeFence(UUID device) {
        fence.close(device);
    }

    /** Stops waiting work of the device but keeps its history. */
    public void disable(UUID device) {
        jdbc.update(
            "update alert_analytics_event_inbox set status=?,processing_started_at=null,processed_at=CURRENT_TIMESTAMP,last_error=null where payload_json like ? and status in (?,?,?)",
            AlertAnalyticsEventInboxStatus.NO_ALERT.name(),
            "%" + device + "%",
            AlertAnalyticsEventInboxStatus.RECEIVED.name(),
            AlertAnalyticsEventInboxStatus.PROCESSING.name(),
            AlertAnalyticsEventInboxStatus.FAILED.name()
        );
        jdbc.update(
            "update alert_rules set enabled=false where scope_type=? and scope_id=?",
            AlertRuleScopeType.DEVICE.name(),
            device
        );
    }

    public void purge(UUID device) {
        jdbc.update(
            "delete from alert_rules where scope_type=? and scope_id=?",
            AlertRuleScopeType.DEVICE.name(),
            device
        );
        jdbc.update(
            "delete from notification_attempts where alert_id in (select id from alerts where device_id=?)",
            device
        );
        jdbc.update(
            "delete from alert_analytics_event_inbox where payload_json like ?",
            "%" + device + "%"
        );
        jdbc.update(
            "delete from alert_events where alert_id in (select id from alerts where device_id=?)",
            device
        );
        jdbc.update("delete from cfg_rule_alert_private_evidence where device_id=?", device);
        jdbc.update("delete from alerts where device_id=?", device);
        jdbc.update("delete from alert_suppressions where device_id=?", device);
        jdbc.update("delete from maintenance_windows_read_model where device_id=?", device);
    }
}
