ALTER TABLE telemetry.measurements ADD COLUMN data_source_id UUID;
ALTER TABLE telemetry.measurements ADD COLUMN source_revision BIGINT;
ALTER TABLE telemetry.measurements ADD COLUMN observation_clock VARCHAR(16);
ALTER TABLE telemetry.measurements ADD COLUMN live_sample BOOLEAN;
CREATE INDEX idx_measurements_source_clock ON telemetry.measurements
    (account_id, device_id, data_source_id, source_revision, metric_name, recorded_at DESC);
