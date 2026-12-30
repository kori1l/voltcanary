"""Exercise disposable personal and company trials through the local authenticated Gateway."""
import json
import runpy
from enum import Enum
from http import HTTPStatus
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen

helpers = runpy.run_path(str(Path(__file__).with_name("workspace-dashboard-smoke.py")))
api, session, key = (helpers[name] for name in ("api", "session", "key"))
USAGE = "/accounts/current/usage"
TIMEOUT_SECONDS = 30
WORKSPACE = "X-Organization-Workspace"


class Plan(str, Enum):
    TRIAL = "TRIAL"


class Meter(str, Enum):
    DEVICE = "DEVICE"


class Capability(str, Enum):
    EQUIPMENT = "EQUIPMENT"


class Reason(str, Enum):
    EXHAUSTED = "EXHAUSTED"


def upload(actor, body, receipt, expected):
    request = Request(helpers["BASE"] + "/devices/imports/csv", data=body.encode(),
                      headers={"Content-Type": "text/plain", "Authorization": "Bearer " + actor["token"], **receipt})
    try:
        response = urlopen(request, timeout=TIMEOUT_SECONDS)
    except HTTPError as error:
        response = error
    with response:
        assert response.status == expected, response.status
        return json.load(response)


def main():
    actor = session()
    personal = api("GET", USAGE, actor=actor)
    assert personal["plan"] == Plan.TRIAL
    capacity = personal["remaining"][Meter.DEVICE]
    workspace = api("POST", "/workspaces", {"name": "Usage fixture"}, actor)["id"]
    base = f"/workspaces/{workspace}/resource-accounts/organization"
    api("PUT", base, {"name": "Usage fixture", "reviewed": True}, actor)
    api("PUT", base + "/permissions/" + actor["id"], {"capabilities": [Capability.EQUIPMENT], "reviewed": True}, actor)
    headers = {WORKSPACE: workspace}
    company = api("GET", USAGE, actor=actor, headers=headers)
    assert company["plan"] == Plan.TRIAL
    receipt = {**headers, **key()}
    device = {"name": "Commercial fixture", "type": "FRIDGE"}
    original = api("POST", "/devices", device, actor, headers=receipt)
    assert api("POST", "/devices", device, actor, headers=receipt)["id"] == original["id"]
    api("POST", "/devices", {**device, "name": "Changed"}, actor, HTTPStatus.CONFLICT, receipt)
    assert api("GET", USAGE, actor=actor, headers=headers)["remaining"][Meter.DEVICE] == company["remaining"][Meter.DEVICE] - 1
    assert api("GET", USAGE, actor=actor)["remaining"][Meter.DEVICE] == capacity
    rejected = upload(actor, "Freezer,FRIDGE\n" * (capacity + 1), key(), HTTPStatus.TOO_MANY_REQUESTS)
    assert rejected["reason"] == Reason.EXHAUSTED and rejected["remaining"] == capacity
    assert not api("GET", "/devices", actor=actor)
    receipt = key()
    for _ in range(2):
        assert upload(actor, "Freezer,FRIDGE", receipt, HTTPStatus.OK)["importedCount"] == 1
    assert api("GET", USAGE, actor=actor)["remaining"][Meter.DEVICE] == capacity - 1
    print("PASS personal and company trials, isolation, receipt replay, conflict and atomic CSV denial")


if __name__ == "__main__":
    from docker_lease import lease
    with lease("commercial-usage-smoke"):
        main()
