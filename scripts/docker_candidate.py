"""Run a committed checkout in a fresh Compose project on the standard ports."""
import json
import os
from pathlib import Path
import subprocess
import sys
import time
from urllib.request import urlopen

from docker_lease import PROJECT, PROJECT_LABEL, ROOT, git

STARTUP_SECONDS = 900
PROBE_SECONDS = 3
GATEWAY_SERVICE = "api-gateway"
GATEWAY_PORT = 8080


def wait_gateway(compose):
    address = subprocess.check_output([*compose, "port", GATEWAY_SERVICE, str(GATEWAY_PORT)],
                                      text=True).strip().splitlines()[0]
    port = int(address.rsplit(":", 1)[1])
    deadline = time.monotonic() + STARTUP_SECONDS
    while time.monotonic() < deadline:
        try:
            with urlopen(f"http://127.0.0.1:{port}/actuator/health", timeout=PROBE_SECONDS):
                return
        except OSError:
            time.sleep(PROBE_SECONDS)
    raise RuntimeError("Gateway readiness timed out")


def running(project):
    return subprocess.check_output(
        ["docker", "ps", "-q", "--no-trunc", "--filter", f"label={PROJECT_LABEL}={project}"],
        text=True,
    ).splitlines()


def run_candidate(record, command, pause_shared):
    if record["dirty"] or Path.cwd().resolve() != ROOT:
        raise RuntimeError("Run from a clean, committed checkout root")
    project = record["project"]
    compose = ["docker", "compose", "-p", project, "-f", str(ROOT / "docker-compose.yml"),
               "--profile", "app", "--profile", "observability"]
    os.environ["COMPOSE_FILE"] = str(ROOT / "docker-compose.yml")
    os.environ["CONNECTIVITY_PROJECT"] = project
    subprocess.run([*compose, "config", "--quiet"], check=True)
    prior = running(PROJECT)
    if prior and not pause_shared:
        raise RuntimeError("Shared stack running. Schedule an exclusive --pause-shared window.")
    manifest = Path(os.environ["VC_RUN_DIR"]) / "resume.json"
    manifest.write_text(json.dumps(dict(project=project, prior=prior)), encoding="utf-8")
    print(manifest, file=sys.stderr, flush=True)
    try:
        if prior:
            subprocess.run(["docker", "stop", *prior], check=True)
        subprocess.run([*compose, "up", "-d"], check=True, timeout=STARTUP_SECONDS)
        wait_gateway(compose)
        result = subprocess.call(command, cwd=ROOT)
        if git("rev-parse", "HEAD") != record["head"] or git("status", "--porcelain"):
            raise RuntimeError("Checkout changed during qualification")
        return result
    finally:
        try:
            subprocess.run([*compose, "down"], check=True)
        finally:
            if prior:
                subprocess.run(["docker", "start", *prior], check=True)
