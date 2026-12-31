package com.voltcanary.simulator.repository;

import com.voltcanary.common.web.JdbcDeviceFence;
import com.voltcanary.simulator.domain.SimulationRunStatus;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** All rows of one device across the simulator tables, and the fence that stops new ones. */
@Repository
public class DeviceHistoryRepository {

    private static final String STOP_REASON = "Device deleted";

    private final JdbcTemplate jdbc;
    private final JdbcDeviceFence fence;

    public DeviceHistoryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        fence = new JdbcDeviceFence(jdbc);
    }

    /** Holds the fence until the transaction of the caller ends. */
    public boolean writable(UUID device) {
        return fence.writable(device);
    }

    public void closeFence(UUID device) {
        fence.close(device);
    }

    public void disable(UUID device) {
        jdbc.update(
            "update simulation_runs set status=?, active_key=null, lease_until=null, stopped_at=CURRENT_TIMESTAMP, stop_reason=? where device_id=? and active_key is not null",
            SimulationRunStatus.STOPPED.name(),
            STOP_REASON,
            device
        );
        jdbc.update("update simulation_configs set source_token=null where device_id=?", device);
    }

    public void purge(UUID device) {
        jdbc.update("delete from simulation_configs where device_id=?", device);
    }
}
