create table threshold_observations (
    rule_id uuid primary key references alert_rules(id) on delete cascade,
    rule_version integer not null,
    observed_at timestamp with time zone not null,
    active_alert_id uuid references alerts(id) on delete set null
);
