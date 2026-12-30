ALTER TABLE usage_device ADD COLUMN demo_expires_at timestamp with time zone;
CREATE INDEX usage_demo_expiry ON usage_device(temporary_demo,demo_expires_at);
