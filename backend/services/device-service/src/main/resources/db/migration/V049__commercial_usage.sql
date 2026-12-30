CREATE TABLE usage_guard (id integer primary key, stopped boolean not null);
INSERT INTO usage_guard VALUES (1, false);
CREATE TABLE usage_revision (
 id uuid primary key, agreement_id uuid not null, payer_id uuid not null, payment_reference varchar(180),
 plan_kind varchar(24) not null, state varchar(24) not null, starts_at timestamp with time zone not null,
 ends_at timestamp with time zone not null, period_days integer not null, price_micros bigint not null,
 limits_json text not null, check (ends_at > starts_at and price_micros >= 0 and period_days > 0)
);
CREATE TABLE usage_allocation (
 account_id uuid not null references accounts(id), revision_id uuid not null references usage_revision(id),
 primary key(account_id, revision_id)
);
CREATE TABLE usage_audit (
 id uuid primary key, actor_id uuid not null, action varchar(32) not null, subject_id uuid not null,
 recorded_at timestamp with time zone not null, prior_end timestamp with time zone
);
CREATE TABLE usage_operation (
 account_id uuid not null, operation_id uuid not null, revision_id uuid not null references usage_revision(id),
 agreement_id uuid not null, period_start timestamp with time zone not null, recorded_at timestamp with time zone not null,
 meter varchar(32) not null, digest varchar(128) not null, phase varchar(24) not null, units bigint not null,
 remaining bigint not null, reserved_tokens bigint not null, reserved_micros bigint not null,
 deadline timestamp with time zone not null, outcome varchar(24), input_tokens bigint, output_tokens bigint,
 actual_micros bigint, primary key(account_id, operation_id),
 check (units>0 and remaining>=0 and remaining<=units and reserved_tokens>=0 and reserved_micros>=0)
);
CREATE INDEX usage_pool ON usage_operation(agreement_id,meter,recorded_at);
CREATE INDEX usage_global ON usage_operation(meter,recorded_at);
CREATE INDEX usage_pending ON usage_operation(phase,deadline);
CREATE TABLE usage_device (
 device_id uuid primary key, account_id uuid not null, operation_id uuid not null, temporary_demo boolean not null,
 foreign key(account_id,operation_id) references usage_operation(account_id,operation_id)
);
CREATE TABLE usage_rate (
 bucket_start timestamp with time zone not null, scope_id uuid not null, meter varchar(32) not null,
 consumed bigint not null, primary key(bucket_start,scope_id,meter)
);
