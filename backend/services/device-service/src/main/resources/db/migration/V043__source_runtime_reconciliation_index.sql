create index idx_device_outbox_source_runtime_latest
    on device_event_outbox (topic, message_key, created_at desc);
