"""Run controlled protocol fixtures against the existing local Compose stack."""
import argparse
import json
import runpy
from uuid import UUID
import os
from fixture_profile import FixtureAction, Protocol
from pathlib import Path
import secrets
import subprocess
import tempfile
import time
from http import HTTPStatus
from urllib.request import urlopen

ROOT = Path(__file__).resolve().parents[2]
HERE = Path(__file__).resolve().parent
PROJECT = os.environ.get("CONNECTIVITY_PROJECT", "voltcanary")
NETWORK = f"{PROJECT}_default"
PREBUILT = os.environ.get("CONNECTIVITY_COMPOSE_OVERRIDE")
HEALTH_URL = os.environ.get("CONNECTIVITY_HEALTH_URL", "http://127.0.0.1:8083/actuator/health")
GATEWAY = os.environ.get("CONNECTIVITY_GATEWAY", "http://127.0.0.1:8080")
IMAGE = "voltcanary-connectivity:local"
BROKER = "vc-check-broker"
SUBSCRIBER = "vc-check-subscriber"
HOST = "vc-qualification-fixtures"
SERVICE = "ingestion-service"
READY_SECONDS = 600
CHECK_SECONDS = 2
REQUEST_SECONDS = 5
RUN_SECONDS = 600
SECRET_BYTES = 24
PORT = 1883
COMPOSE = ["compose", "-p", PROJECT, "-f", "docker-compose.yml"]
if PREBUILT:
    COMPOSE.extend(["-f", PREBUILT])


def docker(*args, **kwargs):
    subprocess.run(["docker", *args], cwd=ROOT, check=True, **kwargs)


def ready():
    deadline = time.monotonic() + READY_SECONDS
    while time.monotonic() < deadline:
        try:
            with urlopen(HEALTH_URL, timeout=REQUEST_SECONDS) as response:
                if response.status == HTTPStatus.OK:
                    return
        except OSError:
            pass
        time.sleep(CHECK_SECONDS)
    raise TimeoutError(SERVICE)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--browser", action="store_true", help="Verify rendered charts in local Chrome")
    args = parser.parse_args()
    if args.browser:
        from browser_check import verify_charts
    docker("build", "-t", IMAGE, str(HERE))
    with tempfile.TemporaryDirectory() as directory:
        base = Path(directory)
        broker = base / "broker"
        broker.mkdir()
        secret = secrets.token_hex(SECRET_BYTES)
        producer = secrets.token_hex(SECRET_BYTES)
        run = secrets.token_hex(SECRET_BYTES)
        (broker / "passwords").write_text(f"reader:{secret}\nwriter:{producer}\n")
        (broker / "acl").write_text(
            "user reader\ntopic read voltcanary/sources/+/telemetry\n"
            f"user writer\ntopic write voltcanary/sources/{run}-MQTT/telemetry\n")
        (broker / "config").write_text(
            f"listener {PORT}\nallow_anonymous false\npassword_file /fixture/passwords\nacl_file /fixture/acl\n")
        settings = {
            "INGESTION_MQTT_ENABLED": "true", "INGESTION_MQTT_BROKER_URL": f"tcp://{BROKER}:{PORT}",
            "INGESTION_MQTT_CLIENT_ID": "qualification-" + run,
            "INGESTION_MQTT_USERNAME": "reader", "INGESTION_MQTT_PASSWORD": secret,
            "INGESTION_CONNECTOR_RUNTIME_ENABLED": "false",
        }
        docker("run", "-d", "--network", NETWORK, "--name", BROKER, "-v", f"{broker}:/fixture",
               "--entrypoint", "sh", "eclipse-mosquitto:2.0.22", "-c",
               "if [ ! -f /fixture/hashed ]; then mosquitto_passwd -U /fixture/passwords && touch /fixture/hashed || exit 1; fi; exec mosquitto -c /fixture/config")
        started = False
        try:
            options = [arg for name in settings for arg in ("-e", name)]
            build = [] if PREBUILT else [
                   "sh", "-ec",
                   "if [ ! -f /tmp/built ]; then "
                   "mkdir -p /tmp/candidate; tar --exclude=target -cf - . | tar -xf - -C /tmp/candidate; "
                   "cd /tmp/candidate; flock /root/.m2/.voltcanary-maven-install.lock "
                   "mvn -pl services/ingestion-service -am -Dmaven.test.skip=true install; "
                   "touch /tmp/built; fi; cd /tmp/candidate; "
                   "exec mvn -f services/ingestion-service/pom.xml -Dmaven.test.skip=true spring-boot:run"]
            docker(*COMPOSE, "run", "-d", "--no-deps", "--name", SUBSCRIBER, *options,
                   SERVICE, *build, env={**os.environ, **settings})
            started = True
            ready()
            env = dict(os.environ, SUBSCRIBER=SUBSCRIBER, WRITER_PASSWORD=producer, RUN_ID=run, BROKER=BROKER, HOST=HOST)
            session = runpy.run_path(str(HERE.parent / "workspace-dashboard-smoke.py"))["session"]
            session.__globals__["BASE"] = GATEWAY
            accounts = {mode: session() for mode in Protocol}
            results = {}
            cmd = ["docker", "run", "--rm", "-i", "--name", HOST, "--network", NETWORK,
                   "-v", f"{ROOT / 'scripts'}:/checks:ro", "-e", "WRITER_PASSWORD",
                   "-e", "SUBSCRIBER", "-e", "RUN_ID", "-e", "HOST", "-e", "BROKER", IMAGE,
                   "timeout", str(RUN_SECONDS), "python", "-u", "connectivity/scenarios.py"]
            with subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE, env=env, text=True) as proc:
                identities = {mode: {"token": user["token"], "account": user["account"]}
                              for mode, user in accounts.items()}
                proc.stdin.write(json.dumps(identities) + "\n")
                proc.stdin.flush()
                actions = {
                    FixtureAction.RESTART_BROKER: ("restart", BROKER),
                    FixtureAction.STOP_SUBSCRIBER: ("stop", SUBSCRIBER),
                    FixtureAction.START_SUBSCRIBER: ("start", SUBSCRIBER),
                }
                for line in proc.stdout:
                    if line.startswith("{"):
                        row = json.loads(line)
                        UUID(row["device"])
                        results[Protocol(row["protocol"])] = row
                    print(line, end="", flush=True)
                    if line.strip() in actions:
                        action = FixtureAction(line.strip())
                        docker(*actions[action])
                        proc.stdin.write(action.value + "\n")
                        proc.stdin.flush()
                if proc.wait():
                    raise RuntimeError("Connectivity checks failed")
            if set(results) != set(Protocol):
                raise RuntimeError("Incomplete protocol evidence")
            if args.browser:
                verify_charts(accounts, results)
        finally:
            try:
                if started:
                    docker("rm", "-f", SUBSCRIBER)
            finally:
                docker("rm", "-f", BROKER)


if __name__ == "__main__":
    import sys
    from pathlib import Path
    sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
    from docker_lease import lease
    with lease("run"):
        main()
