"""Local restore drill. Only the fresh, network-isolated database receives writes."""
import argparse
from contextlib import contextmanager
from datetime import datetime, timezone
from enum import Enum
import json
import os
from pathlib import Path
import re
import secrets
import subprocess
import time
from uuid import UUID

from fixture_profile import Protocol

ROOT = Path(__file__).resolve().parents[2]
COMMAND_TIMEOUT_SECONDS = 180
READY_SECONDS = 60
POLL_SECONDS = 1
SECRET_BYTES = 24
DATABASE_IMAGE = "timescale/timescaledb:2.17.2-pg16"
ARCHIVE_FORMAT = "custom"
SNAPSHOT_PATTERN = re.compile(r"[0-9A-F]+-[0-9A-F]+-[0-9]+")
POSTGRES = "voltcanary-postgres-1"
TIMESCALE = "voltcanary-timescaledb-1"
PSQL = ["psql", "-XqAt", "-v", "ON_ERROR_STOP=1"]


class Database(str, Enum):
    IDENTITY = "voltcanary_identity"
    DEVICE = "voltcanary_device"
    ALERTS = "voltcanary_alerts"
    DASHBOARD = "voltcanary_dashboard"
    TELEMETRY = "voltcanary_telemetry"


TABLES = {
    Database.IDENTITY: ("users", "workspaces", "workspace_members", "workspace_teams"),
    Database.DEVICE: ("accounts", "devices", "data_sources", "usage_revision", "usage_allocation",
                      "workspace_resource_grants"),
    Database.ALERTS: ("alert_rules", "alerts", "notification_channels", "notification_attempts"),
    Database.DASHBOARD: ("dashboards", "dashboard_revisions", "dashboard_grants"),
}
READINGS = ("public.telemetry_readings", "telemetry.measurements")


def execute(*args, data=None, env=None):
    result = subprocess.run(["docker", *args], cwd=ROOT, env=env, input=data, capture_output=True,
                            timeout=COMMAND_TIMEOUT_SECONDS)
    if result.returncode:
        # pg_restore diagnostics may include row contents. Never print them.
        raise RuntimeError(f"Database drill command {args[0]} failed with exit {result.returncode}")
    return result.stdout


def command(container, database, binary, *args):
    return ["exec", "-i", container, "sh", "-ec",
            'exec "$0" -U "$POSTGRES_USER" -d "$@"', binary, database.value, *args]


def sql(container, database, statement):
    return execute(*command(container, database, *PSQL), data=statement.encode()).decode().strip()


@contextmanager
def snapshot(database):
    with subprocess.Popen(["docker", *command(POSTGRES, database, *PSQL)], stdin=subprocess.PIPE,
                          stdout=subprocess.PIPE, text=True) as process:
        process.stdin.write("BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY; SELECT pg_export_snapshot();\n")
        process.stdin.flush()
        token = process.stdout.readline().strip()
        if not SNAPSHOT_PATTERN.fullmatch(token):
            process.stdin.close()
            raise RuntimeError("Cannot export a consistent snapshot")
        try:
            yield token
        finally:
            process.stdin.close()
            process.wait(timeout=COMMAND_TIMEOUT_SECONDS)


@contextmanager
def isolated_database():
    env = {**os.environ, "POSTGRES_PASSWORD": secrets.token_hex(SECRET_BYTES)}
    target = execute("run", "-d", "--network", "none", "--cpus=1", "-e", "POSTGRES_PASSWORD",
                     "-e", "POSTGRES_USER=postgres", DATABASE_IMAGE, env=env).decode().strip()
    try:
        deadline = time.monotonic() + READY_SECONDS
        while time.monotonic() < deadline:
            try:
                execute("exec", target, "pg_isready", "-h", "127.0.0.1", "-U", "postgres")
                break
            except RuntimeError:
                time.sleep(POLL_SECONDS)
        else:
            raise TimeoutError("Isolated database startup")
        yield target
    finally:
        execute("rm", "-fv", target)


def capture_database(database, tables):
    # Compare independent of heap order. Include every column, including opaque references.
    query = " UNION ALL ".join(
        f"SELECT '{table}', count(*), sum(hashtextextended(to_jsonb(t)::text,0)::numeric) FROM {table} t"
        for table in tables) + " ORDER BY 1;"
    with snapshot(database) as token:
        expected = sql(POSTGRES, database,
                       f"BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY; SET TRANSACTION SNAPSHOT '{token}'; "
                       f"SET TIME ZONE 'UTC'; {query} COMMIT;")
        archive = execute(*command(POSTGRES, database, "pg_dump", "--no-owner", "--no-acl",
                                   "--format", ARCHIVE_FORMAT, "--snapshot", token))
    return archive, query, expected


def capture_series(ids):
    database = Database.TELEMETRY
    schema = execute(*command(TIMESCALE, database, "pg_dump", "--no-owner", "--no-acl", "--schema-only",
                              "--section=pre-data", "-t", READINGS[0], "-t", READINGS[1]))
    samples = {}
    for table in READINGS:
        query = f"SELECT * FROM {table} WHERE device_id IN ({ids}) ORDER BY device_id, recorded_at"
        if table == READINGS[1]:
            query += ", source_id, metric_name"
        else:
            query += ", id"
        copy = f"COPY ({query}) TO STDOUT WITH (FORMAT binary);"
        samples[table] = (copy, execute(*command(TIMESCALE, database, *PSQL), data=copy.encode()))
    return schema, samples


def restore(target, database, backup):
    archive, query, expected = backup
    execute("exec", target, "createdb", "-U", "postgres", database.value)
    execute(*command(target, database, "pg_restore", "--no-acl", "--no-owner", "--exit-on-error"),
            data=archive)
    actual = sql(target, database, "SET TIME ZONE 'UTC'; " + query)
    if actual != expected:
        raise AssertionError(f"Restored row contents differ in {database.value}")
    print("PASS", database.value, {row.split("|")[0]: int(row.split("|")[1])
                                  for row in actual.splitlines()}, flush=True)


def verify_accounts(target, ids):
    owners = sql(target, Database.DEVICE, f"""
        SELECT DISTINCT d.id,d.account_id,a.user_id FROM devices d
        JOIN accounts a ON d.account_id=a.id
        JOIN usage_allocation u ON u.account_id=a.id
        JOIN usage_revision r ON r.id=u.revision_id
        JOIN data_sources s ON s.device_id=d.id
        WHERE d.id IN ({ids}) AND NOT s.enabled ORDER BY d.id
    """)
    rows = [tuple(UUID(value) for value in row.split("|")) for row in owners.splitlines()]
    if len(rows) != len(Protocol) or any(len(set(values)) != len(Protocol) for values in zip(*rows)):
        raise AssertionError("Expected distinct devices, trial accounts and users with stopped sources")
    users = ",".join(f"'{user}'" for _, _, user in rows)
    count = sql(target, Database.IDENTITY, f"SELECT count(*) FROM users WHERE id IN ({users})")
    if int(count) != len(rows):
        raise AssertionError("Missing restored account owner")
    missing = sql(target, Database.IDENTITY, """
        SELECT count(*) FROM workspace_members m
        LEFT JOIN users u ON m.user_id=u.id
        LEFT JOIN workspaces w ON m.workspace_id=w.id
        WHERE u.id IS NULL OR w.id IS NULL
    """)
    if int(missing):
        raise AssertionError("Orphan workspace membership")
    print("PASS trial allocations, stopped sources, user ownership and membership references")
    return "\n".join(f"{device}|{account}" for device, account, _ in rows)


def verify_series(target, backup, ids):
    schema, samples = backup
    database = Database.TELEMETRY
    execute("exec", target, "createdb", "-U", "postgres", database.value)
    sql(target, database, "CREATE EXTENSION IF NOT EXISTS timescaledb; CREATE SCHEMA telemetry;")
    execute(*command(target, database, *PSQL), data=schema)
    sql(target, database, "SELECT create_hypertable('telemetry.measurements','recorded_at');")
    for table, (copy, payload) in samples.items():
        execute(*command(target, database, *PSQL, "-c", f"COPY {table} FROM STDIN WITH (FORMAT binary)"),
                data=payload)
        if execute(*command(target, database, *PSQL), data=copy.encode()) != payload:
            raise AssertionError(f"Telemetry sample differs in {table}")
    owners = verify_accounts(target, ids)
    for table in READINGS:
        readings = sql(target, database, f"SELECT DISTINCT device_id,account_id FROM {table} ORDER BY device_id")
        if owners != readings:
            raise AssertionError(f"Unexpected account bindings in {table}")
    linked = sql(target, Database.ALERTS, f"""
        SELECT DISTINCT a.device_id,a.account_id FROM alerts a
        JOIN notification_attempts n ON n.alert_id=a.id AND n.account_id=a.account_id
        JOIN notification_channels c ON c.id=n.channel_id AND c.account_id=a.account_id
        JOIN alert_rules r ON a.rule_id=r.id::text AND r.account_id=a.account_id
        WHERE a.device_id IN ({ids}) AND n.sent_at IS NOT NULL ORDER BY a.device_id
    """)
    if linked != owners:
        raise AssertionError("Alert ownership or delivery history missing")
    print("PASS restored device, alert, delivery and telemetry ownership")
    print("Restored readings and last observed UTC time",
          sql(target, database, "SET TIME ZONE 'UTC'; SELECT count(*),max(recorded_at) FROM telemetry_readings"))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("evidence", type=Path, help="Log from a successful connectivity run")
    args = parser.parse_args()
    rows = [json.loads(line) for line in args.evidence.read_text(encoding="utf-8-sig").splitlines()
            if line.startswith("{")]
    devices = {Protocol(row["protocol"]): UUID(row["device"]) for row in rows}
    if len(rows) != len(Protocol) or len(devices) != len(Protocol) or len(set(devices.values())) != len(Protocol):
        raise ValueError("Provide exactly one trial device per protocol mode")
    ids = ",".join(f"'{device}'" for device in devices.values())
    print("Capture UTC", datetime.now(timezone.utc).isoformat(), flush=True)
    backups = {db: capture_database(db, tables) for db, tables in TABLES.items()}
    series = capture_series(ids)
    start = time.monotonic()
    with isolated_database() as target:
        for database, backup in backups.items():
            restore(target, database, backup)
        verify_series(target, series, ids)
        print(f"Isolated database restore and comparison seconds {time.monotonic() - start:.1f}")


if __name__ == "__main__":
    import sys
    from pathlib import Path
    sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
    from docker_lease import lease
    with lease("restore"):
        main()
