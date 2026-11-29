create index idx_measurements_device_latest
    on telemetry.measurements (device_id, recorded_at desc);
