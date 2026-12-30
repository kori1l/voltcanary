"""Authenticated organization handover against the local Compose Gateway only."""
import json
import runpy
import time
import uuid
from datetime import datetime, timedelta, timezone
from enum import Enum
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from threading import Event, Thread
from urllib.parse import urlencode

helpers = runpy.run_path(str(Path(__file__).with_name("workspace-dashboard-smoke.py")))
api, session, key = (helpers[name] for name in ("api", "session", "key"))
WORKSPACE_HEADER = "X-Organization-Workspace"
POLL_SECONDS = 1
OWNER_TIMEOUT_SECONDS = 90
SAMPLE_MARGIN = timedelta(minutes=1)
SUPPORT_WINDOW = timedelta(minutes=15)
METRIC = "temperatureC"
BASELINE_CELSIUS = 4.0
THRESHOLD_CELSIUS = 9.0
UPDATED_THRESHOLD_CELSIUS = 10.0
ALARM_CELSIUS = 15.0
DYNAMIC_PORT = 0
MAX_WEBHOOK_BYTES = 65536
MAX_CHUNK_LINE_BYTES = 64
CHUNK_LENGTH_BASE = 16
DASHBOARD_SCHEMA = 1
WIDGET_VERSION = 1


class ReadAction(str, Enum):
    DEVICE = "device.read"
    TELEMETRY = "telemetry.read"


class AuditAction(str, Enum):
    SUPPORT_DENIED = "SUPPORT_DENIED"
    RULE_UPDATED = "RULE_UPDATED"
    DASHBOARD_PUBLISHED = "DASHBOARD_PUBLISHED"


class Capability(str, Enum):
    EQUIPMENT = "EQUIPMENT"
    SOURCES = "SOURCES"
    RULES = "RULES"
    DELIVERY = "DELIVERY"
    DASHBOARDS = "DASHBOARDS"


def wait_for(check):
    deadline = time.monotonic() + OWNER_TIMEOUT_SECONDS
    while not check():
        if time.monotonic() >= deadline:
            raise TimeoutError(check.__name__)
        time.sleep(POLL_SECONDS)


def verify_controls(org, installer, customer, device):
    units = org + "/units"
    parent = api("POST", units, {"name": "Operations"}, installer)
    child = api("POST", units, {"name": "Field", "parentId": parent["id"]}, customer)
    api("PUT", units + "/" + parent["id"], {
        "name": parent["name"], "expectedRevision": parent["revision"], "parentId": child["id"]},
        installer, HTTPStatus.CONFLICT)
    assert parent in api("GET", units, actor=installer)
    api("POST", org + "/support", {
        "support": customer["id"], "deviceId": device, "reviewed": True,
        "action": ReadAction.DEVICE, "reason": "Synthetic request",
        "expiresAt": (datetime.now(timezone.utc) + SUPPORT_WINDOW).isoformat()},
        installer, HTTPStatus.FORBIDDEN)
    api("GET", org + "/support/devices/" + device, actor=customer, expected=HTTPStatus.FORBIDDEN)
    api("GET", org + "/audit", actor=customer, expected=HTTPStatus.FORBIDDEN)
    entries = api("GET", org + "/audit", actor=installer)
    assert any(row["action"] == AuditAction.SUPPORT_DENIED and row["actorId"] == customer["id"]
               and row["targetId"] == device for row in entries)
    print("unit cycle rejected, support denial recorded and owner-only access verified", flush=True)


def handover(receiver, delivered, route):
    installer, customer = session(), session()
    private = api("POST", "/devices", {"name": "Private fridge", "type": "FRIDGE"}, installer)["id"]
    workspace = api("POST", "/workspaces", {"name": "North"}, installer)["id"]
    base = f"/workspaces/{workspace}"
    org = base + "/resource-accounts/organization"
    headers = {WORKSPACE_HEADER: workspace}
    api("PUT", base + "/members", {"userId": customer["id"], "role": "MANAGER", "reviewed": True}, installer)
    binding = api("PUT", org, {"name": "North", "reviewed": True}, installer)
    account = binding["accountId"]
    assert account not in (customer["account"], installer["account"])
    for actor in (installer, customer):
        api("GET", "/devices", actor=actor, headers=headers, expected=HTTPStatus.FORBIDDEN)
        api("PUT", org + "/permissions/" + actor["id"],
            {"capabilities": list(Capability), "reviewed": True}, installer)
    print("provisioning and explicit configuration rights passed", flush=True)

    def create(path, body):
        return api("POST", path, body, installer, headers=headers)

    old = create("/locations", {"name": "Cold room A"})["id"]
    new = create("/locations", {"name": "Cold room B"})["id"]
    equipment = {"name": "North fridge", "type": "FRIDGE", "locationId": old}
    device = create("/devices", equipment)["id"]
    verify_controls(org, installer, customer, device)
    assert [row["id"] for row in api("GET", "/devices", actor=installer)] == [private]
    api("GET", "/devices/" + private, actor=installer, expected=HTTPStatus.NOT_FOUND, headers=headers)
    sources = f"/devices/{device}/data-sources"
    source = create(sources, {"sourceType": "SENSOR", "protocol": "REST", "externalId": "north-" + device})
    token = create(sources + "/" + source["id"] + "/token", None)["token"]
    for actor in (installer, customer):
        for action in ReadAction:
            api("POST", base + "/resource-grants", {"reviewed": True, "grant": {
                "subjectKind": "USER", "subjectId": actor["id"], "accountId": account,
                "action": action, "scopeKind": "DEVICE", "resourceId": device}}, installer)

    def ingest(celsius):
        moment = datetime.now(timezone.utc)
        reading = {"deviceId": device, "sourceId": source["externalId"],
                   "timestamp": moment.isoformat(), "metrics": {METRIC: celsius}}
        result = api("POST", "/ingestion/readings", reading, {"token": token}, HTTPStatus.ACCEPTED)
        assert result["acceptedCount"]
        return moment

    initial = ingest(BASELINE_CELSIUS)
    def baseline_visible():
        now = datetime.now(timezone.utc).isoformat()
        body = {"userId": customer["id"], "accountId": account, "workspaceId": workspace,
                "time": {"from": (initial - SAMPLE_MARGIN).isoformat(), "to": now, "asOf": now},
                "metrics": [METRIC], "deviceIds": [device], "rows": 1, "projections": ["summaries"]}
        evidence = api("POST", f"/telemetry/workspaces/{workspace}/query", body, customer)
        return any(row["metric"] == METRIC and row["minimum"] == BASELINE_CELSIUS
                   for row in evidence["summaries"])

    wait_for(baseline_visible)
    export = f"/telemetry/devices/{device}/readings/export?" + urlencode({
        "from": (initial - SAMPLE_MARGIN).isoformat(), "to": datetime.now(timezone.utc).isoformat(),
        "metric": METRIC})
    assert api("GET", export, actor=installer, headers=headers)
    api("PATCH", "/devices/" + device, {**equipment, "locationId": new}, installer, headers=headers)
    assert baseline_visible()
    print("historical sample available after room move", flush=True)
    widget = {"id": "inventory", "type": "fleet-count", "typeVersion": WIDGET_VERSION,
              "title": "North", "binding": {"mode": "FIXED", "deviceIds": [device]},
              "query": {}, "presentation": {"visualization": "donut"}, "navigation": {}, "payload": {}}
    definition = {"schemaVersion": DASHBOARD_SCHEMA, "name": "North", "description": "",
                  "defaultContext": {}, "sections": [], "widgets": [widget], "layouts": {}}
    dash = api("POST", "/dashboards", {"definition": definition}, installer,
               HTTPStatus.CREATED, {**headers, **key()})["id"]
    dashboard = "/dashboards/" + dash
    draft = api("GET", dashboard + "/draft", actor=installer, headers=headers)
    api("POST", dashboard + "/publish", {"draftEtag": draft["etag"]}, installer,
        headers={**headers, **key(), "If-Match": '"' + draft["etag"] + '"'})
    print("dashboard published", flush=True)
    channel = api("POST", "/alerts/notification-channels", {
        "name": "Local receiver", "channelType": "WEBHOOK", "enabled": True,
        "config": {"url": f"http://host.docker.internal:{receiver.server_port}{route}"}},
        customer, HTTPStatus.CREATED, headers)
    assert channel["accountId"] == account
    rule = api("POST", "/alert-rules", {
        "name": "North overtemperature", "ruleType": "THRESHOLD", "enabled": True,
        "scopeType": "DEVICE", "scopeId": device, "metric": METRIC,
        "conditionType": "ABOVE_THRESHOLD", "threshold": THRESHOLD_CELSIUS,
        "severity": "WARNING", "notificationChannelIds": [channel["id"]]},
        installer, HTTPStatus.CREATED, headers)
    assert rule["accountId"] == account
    forged = {"X-Organization-Agent-Proof": "untrusted", "X-Organization-Agent-Request": str(uuid.uuid4())}
    api("PUT", "/alert-rules/" + rule["id"], {"threshold": UPDATED_THRESHOLD_CELSIUS},
        installer, headers={**headers, **forged})
    rule_audit = "/alert-rules/organization-audit"
    dashboard_audit = "/dashboards/organization-audit"
    api("GET", rule_audit, actor=customer, headers=headers, expected=HTTPStatus.FORBIDDEN)
    entries = api("GET", rule_audit, actor=installer, headers=headers)
    update = next(row for row in entries if row["action"] == AuditAction.RULE_UPDATED)
    assert update["actorId"] == installer["id"] and update["targetId"] == rule["id"]
    assert update["before"]["threshold"] == THRESHOLD_CELSIUS
    assert update["after"]["threshold"] == UPDATED_THRESHOLD_CELSIUS
    assert not update.get("aiCorrelationId")
    journal = [*entries, *api("GET", org + "/audit", actor=installer),
               *api("GET", dashboard_audit, actor=installer, headers=headers)]
    assert all(row["accountId"] == account and row["workspaceId"] == workspace for row in journal)
    assert any(row["action"] == AuditAction.DASHBOARD_PUBLISHED for row in journal)
    assert not any(secret in json.dumps(journal) for secret in (token, route, "host.docker.internal"))
    print("restricted audit, redaction and threshold history passed", flush=True)
    south = api("POST", "/workspaces", {"name": "South"}, installer)["id"]
    other = {WORKSPACE_HEADER: south}
    south_org = f"/workspaces/{south}/resource-accounts/organization"
    api("PUT", south_org, {"name": "South", "reviewed": True}, installer)
    api("PUT", south_org + "/permissions/" + installer["id"],
        {"capabilities": list(Capability), "reviewed": True}, installer)
    twin = api("POST", "/devices", {"name": equipment["name"], "type": equipment["type"]},
               installer, headers=other)
    assert twin["id"] != device
    assert not api("GET", rule_audit, actor=installer, headers=other)
    assert not api("GET", dashboard_audit, actor=installer, headers=other)
    assert [item["id"] for item in api("GET", "/devices", actor=installer, headers=other)] == [twin["id"]]
    api("GET", "/devices/" + device, actor=installer, expected=HTTPStatus.NOT_FOUND, headers=other)
    api("GET", export, actor=installer, expected=HTTPStatus.FORBIDDEN, headers=other)
    api("GET", "/alert-rules/" + rule["id"], actor=installer, expected=HTTPStatus.NOT_FOUND, headers=other)
    api("POST", dashboard + "/query", {}, installer, HTTPStatus.FORBIDDEN, other)
    chat = "/ai-agent/conversations"
    conversation = str(uuid.uuid4())
    api("POST", chat, {"conversationId": conversation}, installer, headers=headers)
    assert conversation in json.dumps(api("GET", chat, actor=installer, headers=headers))
    assert conversation not in json.dumps(api("GET", chat, actor=installer, headers=other))
    assert conversation not in json.dumps(api("GET", chat, actor=installer))
    assert api("POST", dashboard + "/query", {}, installer, headers=headers)["panels"]
    print("two companies, identical names, scoped exports, dashboard and conversation isolation passed", flush=True)
    api("POST", base + "/transfer", {"userId": customer["id"], "reviewed": True}, installer)
    api("GET", rule_audit, actor=installer, headers=headers, expected=HTTPStatus.FORBIDDEN)
    assert update in api("GET", rule_audit, actor=customer, headers=headers)
    api("GET", "/devices", actor=installer, expected=HTTPStatus.FORBIDDEN, headers=headers)
    api("GET", "/devices/export.csv", actor=installer, expected=HTTPStatus.FORBIDDEN, headers=headers)
    api("GET", export, actor=installer, expected=HTTPStatus.FORBIDDEN, headers=headers)
    api("POST", dashboard + "/query", {}, installer, HTTPStatus.FORBIDDEN, headers)
    api("GET", chat, actor=installer, expected=HTTPStatus.NOT_FOUND, headers=headers)
    assert [item["id"] for item in api("GET", "/devices", actor=installer, headers=other)] == [twin["id"]]
    assert api("GET", org, actor=customer)["accountId"] == account
    assert api("GET", "/devices/" + private, actor=installer)["id"] == private
    api("GET", "/devices/" + private, actor=customer, expected=HTTPStatus.NOT_FOUND, headers=headers)
    assert api("GET", "/devices/" + device, actor=customer, headers=headers)["locationId"] == new
    saved = api("GET", dashboard, actor=customer, headers=headers)
    assert saved["definition"]["widgets"][0]["binding"]["deviceIds"] == [device]
    panel = api("POST", dashboard + "/query", {}, customer, headers=headers)
    assert panel["panels"][0]["evaluatedCount"] == 1
    assert not delivered.is_set()
    print("handover and saved binding passed", flush=True)
    receiver.expected = {"deviceId": device, "accountId": account, "channelId": channel["id"]}
    try:
        ingest(ALARM_CELSIUS)
        assert delivered.wait(OWNER_TIMEOUT_SECONDS), "Missing post-handover delivery"
    finally:
        api("POST", "/alerts/notification-channels/" + channel["id"] + "/disable",
            actor=customer, headers=headers)
    print("post-handover webhook received", flush=True)


def main():
    route = "/" + uuid.uuid4().hex
    delivered = Event()

    class Receiver(BaseHTTPRequestHandler):
        def body(self):
            if self.headers.get("Transfer-Encoding", "").lower() != "chunked":
                length = int(self.headers.get("Content-Length", "0"))
                if not 0 < length <= MAX_WEBHOOK_BYTES:
                    raise ValueError()
                return self.rfile.read(length)
            result = bytearray()
            while True:
                size = int(self.rfile.readline(MAX_CHUNK_LINE_BYTES).strip(), CHUNK_LENGTH_BASE)
                if size < 0 or size + len(result) > MAX_WEBHOOK_BYTES:
                    raise ValueError()
                result.extend(self.rfile.read(size))
                if self.rfile.read(len(b"\r\n")) != b"\r\n":
                    raise ValueError()
                if not size:
                    return result

        def do_POST(self):
            try:
                if self.path != route:
                    raise ValueError()
                payload = json.loads(self.body())
            except ValueError:
                self.send_error(HTTPStatus.BAD_REQUEST)
                return
            expected = self.server.expected
            if expected and payload.get("alertId") and expected.items() <= payload.items():
                delivered.set()
            self.send_response(HTTPStatus.NO_CONTENT)
            self.end_headers()

        def log_message(self, *args):
            pass

    with ThreadingHTTPServer(("", DYNAMIC_PORT), Receiver) as receiver:
        receiver.expected = {}
        worker = Thread(target=receiver.serve_forever, daemon=True)
        worker.start()
        try:
            handover(receiver, delivered, route)
        finally:
            receiver.shutdown()
            worker.join()


if __name__ == "__main__":
    from docker_lease import lease
    with lease("organization-handover"):
        main()
