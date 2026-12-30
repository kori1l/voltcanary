"""Cooperative, process-scoped local Compose coordination. No daemon required."""
import argparse
from contextlib import contextmanager
from datetime import datetime, timezone
from enum import Enum
import json
import math
import os
from pathlib import Path
import subprocess
import sys
import time
from uuid import uuid4

ROOT = Path(__file__).resolve().parents[1]
STATE = Path(os.environ.get("LOCALAPPDATA", Path.home() / ".local/share")) / "VoltCanary/docker"
PROJECT = "voltcanary"
PROJECT_ENV = "COMPOSE_PROJECT_NAME"
TOKEN_ENV = "VC_DOCKER_LEASE"
WAIT_ENV = "VC_DOCKER_WAIT_SECONDS"
DEFAULT_WAIT_SECONDS = 1800
POLL_SECONDS = 0.25
LOCK_BYTES = 1
OWNER = "owner.json"
LEASE = "shared.lock"
BUSY_EXIT = 75
PROJECT_LABEL = "com.docker.compose.project"
WORKDIR_LABEL = PROJECT_LABEL + ".working_dir"


class Action(str, Enum):
    STATUS = "status"
    HOLD = "hold"
    RUN = "run"
    CANDIDATE = "candidate"


class Event(str, Enum):
    ACQUIRED = "acquired"
    RELEASED = "released"


@contextmanager
def environment(values):
    previous = {key: os.getenv(key) for key in values}
    try:
        os.environ.update(values)
        yield
    finally:
        for key, value in previous.items():
            if value is None:
                os.environ.pop(key, None)
            else:
                os.environ[key] = value


def git(*args):
    return subprocess.check_output(["git", "-C", ROOT, *args], text=True).strip()


def try_lock(stream):
    if os.name == "nt":
        import msvcrt
        try:
            msvcrt.locking(stream.fileno(), msvcrt.LK_NBLCK, LOCK_BYTES)
        except PermissionError:
            return False
    else:
        import fcntl
        try:
            fcntl.flock(stream, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            return False
    return True


def owner():
    try:
        return json.loads((STATE / OWNER).read_text(encoding="utf-8"))
    except (FileNotFoundError, json.JSONDecodeError):
        return {}


def public(record):
    return {k: v for k, v in record.items() if k != "token"}


def log(record, event):
    entry = dict(public(record), event=event.value, at=datetime.now(timezone.utc).isoformat())
    with (STATE / "history.jsonl").open("a", encoding="utf-8") as history:
        print(json.dumps(entry), file=history)


def check_directory(directories):
    if any(Path(path).resolve() != ROOT for path in directories):
        raise RuntimeError("Foreign Compose checkout. Use candidate or integrate first.")


def inspect_stack(project):
    lines = subprocess.check_output([
        "docker", "ps", "-a", "--filter", f"label={PROJECT_LABEL}={project}",
        "--format", '{{.Label "' + WORKDIR_LABEL + '"}}',
    ], text=True).splitlines()
    check_directory(lines)


@contextmanager
def lease(purpose, *, candidate=False):
    STATE.mkdir(parents=True, exist_ok=True)
    wait = float(os.environ.get(WAIT_ENV, DEFAULT_WAIT_SECONDS))
    if not math.isfinite(wait) or wait < 0:
        raise ValueError(WAIT_ENV)
    deadline = time.monotonic() + wait
    project = os.environ.get(PROJECT_ENV) or PROJECT
    with (STATE / LEASE).open("a+b") as stream:
        notified = False
        while not try_lock(stream):
            current = owner()
            if current.get("token") and current["token"] == os.environ.get(TOKEN_ENV):
                if candidate or current["root"] != str(ROOT) or current["project"] != project:
                    raise RuntimeError("Nested project or worktree mismatch")
                yield current
                return
            if not notified:
                print("Docker busy", json.dumps(public(current)), file=sys.stderr, flush=True)
                notified = True
            remaining = deadline - time.monotonic()
            if remaining <= 0:
                raise TimeoutError(WAIT_ENV)
            time.sleep(min(POLL_SECONDS, remaining))
        token = uuid4().hex
        if candidate:
            project = "vc-" + uuid4().hex
        record = dict(root=str(ROOT), branch=git("branch", "--show-current"),
                      head=git("rev-parse", "HEAD"), dirty=bool(git("status", "--porcelain")),
                      purpose=purpose, pid=os.getpid(), project=project, token=token,
                      started=datetime.now(timezone.utc).isoformat())
        temporary = STATE / "owner.tmp"
        temporary.write_text(json.dumps(record), encoding="utf-8")
        temporary.replace(STATE / OWNER)
        try:
            log(record, Event.ACQUIRED)
            if not candidate:
                inspect_stack(project)
            output = ROOT / "artifacts" / "parallel" / uuid4().hex
            output.mkdir(parents=True)
            (output / "checkout.json").write_text(json.dumps(public(record)), encoding="utf-8")
            with environment({TOKEN_ENV: token, PROJECT_ENV: project, "VC_RUN_DIR": str(output)}):
                yield record
        finally:
            (STATE / OWNER).unlink(missing_ok=True)
            log(record, Event.RELEASED)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", type=Action)
    parser.add_argument("--purpose", default=ROOT.name)
    parser.add_argument("--pause-shared", action="store_true")
    argv = sys.argv[1:]
    separator = argv.index("--") if "--" in argv else len(argv)
    options = parser.parse_args(argv[:separator])
    command = argv[separator + 1:]
    if options.action is Action.STATUS:
        STATE.mkdir(parents=True, exist_ok=True)
        with (STATE / LEASE).open("a+b") as stream:
            busy = not try_lock(stream)
            print(json.dumps(dict(busy=busy, owner=public(owner()) if busy else None)))
            return BUSY_EXIT if busy else 0
    candidate = options.action is Action.CANDIDATE
    if not candidate and options.pause_shared:
        parser.error("--pause-shared requires candidate")
    if options.action is not Action.HOLD and not command:
        parser.error("Supply -- executable [arguments]")
    with lease(options.purpose, candidate=candidate) as record:
        if options.action is Action.HOLD:
            print(json.dumps({key: os.environ[key] for key in
                              (TOKEN_ENV, PROJECT_ENV, "VC_RUN_DIR")}), flush=True)
            sys.stdin.readline()
            return 0
        if candidate:
            from docker_candidate import run_candidate
            return run_candidate(record, command, options.pause_shared)
        return subprocess.call(command, cwd=ROOT)


if __name__ == "__main__":
    try:
        sys.exit(main())
    except TimeoutError as error:
        print(error, file=sys.stderr)
        sys.exit(BUSY_EXIT)
