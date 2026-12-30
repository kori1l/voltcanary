"""Gateway-driven qualification. The expected values do not come from ingestion."""
import sys
from enum import Enum
from fixture_profile import FixtureAction, Protocol, RECOVERED_W
from http import HTTPStatus
import json
import logging
import os
from pathlib import Path
import runpy
import time
from urllib.request import Request, urlopen
from urllib.error import HTTPError
from datetime import datetime, timedelta, timezone

from paho.mqtt import publish, client
from endpoints import (
    BASELINE_W, Fixtures, INVALID_REGISTER, HOST, HTTP_ROOT, METRIC, MODBUS_PORT, NODE, OPC_PATH,
    POLL_TIMEOUT_SECONDS, REGISTER, SPIKE_W, THRESHOLD_W, UNIT_ID, reading,
)

helpers = runpy.run_path(str(Path(__file__).parents[1] / "workspace-dashboard-smoke.py"))
api, session, key = (helpers[name] for name in ("api", "session", "key"))
GATEWAY = "http://api-gateway:8080"
api.__globals__["BASE"] = GATEWAY
REQUEST_TIMEOUT_SECONDS = 30
HTTP_ATTEMPTS = 3
DEDUP_SECONDS = 3600
INGESTION_PORT = 8083
EXPECTED_REST_BASELINE_COUNT = 2
EXPECTED_CONTROL_COUNT = 2
EXPECTED_MQTT_DUPLICATES = 2
RUN = os.environ["RUN_ID"]
BROKER = os.environ["BROKER"]
WAIT_SECONDS = 90
SAMPLE_SECONDS = 1
STALE_SECONDS = 8
CONTROL_W = 511
REGISTER_OFFSET_W = -65536
POLL = {"pollingInterval": "2s", "timeout": f"{POLL_TIMEOUT_SECONDS}s"}
AT_LEAST_ONCE = 1
PUSH = "/ingestion/readings"
RULES = "/alert-rules"
CHANNELS = "/alerts/notification-channels"


CONFIG = {
    Protocol.REST: ({}, {}),
    Protocol.MQTT: ({}, {}),
    Protocol.HTTP_POLLING: ({**POLL, "url": HTTP_ROOT + "/power"}, {"timestampPath": "timestamp"}),
    Protocol.MODBUS_TCP: ({**POLL, "host": HOST, "port": MODBUS_PORT, "unitId": UNIT_ID},
                          {"registers": [{"metric": METRIC, "address": REGISTER, "function": "HOLDING_REGISTER",
                                          "dataType": "UINT32", "byteOrder": "LITTLE_ENDIAN",
                                          "wordOrder": "LITTLE_ENDIAN", "offset": REGISTER_OFFSET_W, "unit": "W"}]}),
    Protocol.OPC_UA: ({"endpointUrl": OPC_PATH, "securityPolicy": "None", "authenticationMode": "ANONYMOUS",
                       "timestampPolicy": "SOURCE_TIME", "samplingInterval": "250ms", "publishingInterval": "1s",
                       "sessionTimeout": "5s"}, {"nodes": [{"metric": METRIC, "nodeId": NODE, "unit": "W"}]}),
}


def wait(name, probe):
    end = time.monotonic() + WAIT_SECONDS
    while time.monotonic() < end:
        if probe():
            print("PASS", name)
            return
        time.sleep(SAMPLE_SECONDS)
    raise TimeoutError(name)


class Source:
    def __init__(self, actor, mode, suffix="", config=None):
        self.actor = actor
        self.mode = mode
        self.external = f"{RUN}-{mode}{suffix}"
        if mode != Protocol.MQTT:
            self.external += "-" + str(time.time_ns())
        self.device = api("POST", "/devices", {"name": str(mode), "type": "FRIDGE"}, actor, headers=key())["id"]
        adapter, mapping = config or CONFIG[mode]
        base = f"/devices/{self.device}/data-sources"
        source = api("POST", base, {"sourceType": "CUSTOM", "protocol": mode, "externalId": self.external,
                                     "adapterConfig": adapter, "mapping": mapping, "credentialReferences": {}},
                     actor, headers=key())
        self.path = base + "/" + source["id"]
        if mode == Protocol.REST:
            self.token = api("POST", self.path + "/token", actor=actor)["token"]

    def configure(self, config, expected=HTTPStatus.OK):
        adapter, mapping = config
        api("PATCH", self.path, {"sourceType": "CUSTOM", "protocol": self.mode, "externalId": self.external,
                                "adapterConfig": adapter, "mapping": mapping, "credentialReferences": {}},
            self.actor, expected, headers=key())

    def rule(self):
        self.channel = api("POST", CHANNELS, {"name": str(self.mode), "channelType": "WEBHOOK",
                          "config": {"url": HTTP_ROOT + "/delivery"}, "enabled": True}, self.actor, HTTPStatus.CREATED, key())["id"]
        self.rule_id = api("POST", RULES, {"name": str(self.mode), "ruleType": "THRESHOLD",
                           "enabled": True, "scopeType": "DEVICE", "scopeId": self.device,
                           "metric": METRIC, "conditionType": "ABOVE_THRESHOLD", "threshold": THRESHOLD_W,
                           "thresholdUnit": "W", "minPoints": 1, "severity": "HIGH", "cooldownSeconds": 1,
                           "deduplicationWindowSeconds": DEDUP_SECONDS, "notificationChannelIds": [self.channel],
                           "config": {}}, self.actor, HTTPStatus.CREATED, key())["id"]

    def freshness(self):
        source = api("GET", self.path, actor=self.actor)
        assert isinstance(source["configVersion"], str) and source["configVersion"].isdecimal()
        query = (f"accountId={self.actor['account']}&dataSourceId={source['id']}"
                 f"&configVersion={source['configVersion']}&metric={METRIC}")
        return api("GET", f"/telemetry/devices/{self.device}/freshness?{query}", actor=self.actor)

    def confirmed(self):
        snapshot = self.freshness()
        assert snapshot.get("lastStoredReceiptAt"), self.mode
        if self.mode == Protocol.MODBUS_TCP:
            assert not snapshot.get("lastDeviceObservationAt")
            return datetime.fromisoformat(snapshot["lastPollAt"])
        return datetime.fromisoformat(snapshot["lastDeviceObservationAt"])

    def points(self):
        return api("GET", f"/telemetry/devices/{self.device}/readings?metric={METRIC}", actor=self.actor)["points"]

    def at(self, watts):
        points = self.points()
        return bool(points) and max(points, key=lambda p: p["timestamp"])["value"] == watts

    def body(self, sample):
        return dict(sample, sourceId=self.external, deviceId=self.device)

    def push(self, sample):
        request = Request(GATEWAY + PUSH, data=json.dumps(self.body(sample)).encode(), headers={
            "Authorization": "Bearer " + self.token, "Content-Type": "application/json"})
        for attempt in range(HTTP_ATTEMPTS):
            try:
                with urlopen(request, timeout=REQUEST_TIMEOUT_SECONDS) as response:
                    assert response.status == HTTPStatus.ACCEPTED
                    return json.load(response)
            except HTTPError as error:
                if error.code not in (HTTPStatus.GATEWAY_TIMEOUT, HTTPStatus.SERVICE_UNAVAILABLE):
                    raise
                time.sleep(SAMPLE_SECONDS)
        raise TimeoutError("No HTTP acknowledgement after exact retries")

    def mqtt(self, sample):
        publish.single(f"voltcanary/sources/{self.external}/telemetry", json.dumps(sample),
                       qos=AT_LEAST_ONCE, hostname=BROKER, protocol=client.MQTTv311,
                       auth={"username": "writer", "password": os.environ["WRITER_PASSWORD"]})

    def delivered(self, receipts):
        deliveries = [item for item in receipts if item.get("ruleId") == self.rule_id
                      and item["deviceId"] == self.device and item["channelId"] == self.channel]
        if not deliveries:
            return False
        alerts = api("GET", f"/alerts?deviceId={self.device}&ruleId={self.rule_id}", actor=self.actor)
        assert len(alerts) == len(deliveries) == 1
        assert alerts[0]["id"] == deliveries[0]["alertId"]
        spike = min(datetime.fromisoformat(point["timestamp"])
                    for point in self.points() if point["value"] == SPIKE_W)
        assert datetime.fromisoformat(alerts[0]["createdAt"]) >= spike, self.mode
        assert deliveries[0]["accountId"] == self.actor["account"]
        return True


def verify_rejections(sources, endpoints):
    modbus = sources[Protocol.MODBUS_TCP]
    opc = sources[Protocol.OPC_UA]
    wait("invalid Modbus register reached server", endpoints.invalid_read.is_set)
    wait("invalid OPC UA node reached server", endpoints.invalid_node.is_set)
    assert not modbus.points() and not opc.points()
    adapter, mapping = CONFIG[Protocol.OPC_UA]
    opc.configure(({**adapter, "securityPolicy": "Basic256Sha256"}, mapping), HTTPStatus.BAD_REQUEST)
    modbus.configure((CONFIG[Protocol.MODBUS_TCP][0], {"registers": [
        {"metric": METRIC, "address": 65535, "dataType": "UINT32"}]}), HTTPStatus.BAD_REQUEST)
    print("PASS incomplete trust and overflowing register rejected before activation")
    modbus.configure(CONFIG[Protocol.MODBUS_TCP])
    wait("Modbus valid register", lambda: modbus.at(BASELINE_W))
    time.sleep(STALE_SECONDS)
    assert not opc.points()
    assert not endpoints.unexpected_operation.is_set()
    opc.configure(CONFIG[Protocol.OPC_UA])
    print("PASS no partial reads or policy downgrade")


class MqttOutcome(str, Enum):
    INVALID_PAYLOAD = "invalid_payload"
    DUPLICATE = "duplicate"


def check_count(outcome: MqttOutcome, expected: int):
    metric = (f"http://{os.environ['SUBSCRIBER']}:{INGESTION_PORT}/actuator/metrics/"
              f"voltcanary.ingestion.mqtt.messages?tag=outcome:{outcome.value}")
    with urlopen(metric, timeout=REQUEST_TIMEOUT_SECONDS) as response:
        assert json.load(response)["measurements"][0]["value"] == expected, outcome


def perform(action: FixtureAction):
    print(action.value, flush=True)
    if FixtureAction(sys.stdin.readline().strip()) != action:
        raise RuntimeError(action)


def exercise(sources, control, endpoints):
    verify_rejections(sources, endpoints)
    rest, mqtt = sources[Protocol.REST], sources[Protocol.MQTT]
    first = reading(BASELINE_W)
    initial = rest.push(first)
    assert initial["acceptedCount"] + initial["duplicateCount"] == 1
    assert rest.push(first)["duplicateCount"] == 1
    api("POST", PUSH, rest.body(first), {"token": rest.token + "-invalid"}, HTTPStatus.UNAUTHORIZED)
    api("POST", PUSH, rest.body(first), {"token": control.token}, HTTPStatus.FORBIDDEN)
    batch = [rest.body(first), control.body(first), rest.body(reading(BASELINE_W))]
    result = api("POST", PUSH + "/batch", {"readings": batch}, {"token": rest.token}, HTTPStatus.ACCEPTED)
    assert [result[k] for k in ("duplicateCount", "rejectedCount", "acceptedCount")] == [1, 1, 1], result
    forbidden = Source(session(), Protocol.MQTT, "-denied")
    try:
        forbidden.mqtt(reading(SPIKE_W))
        mqtt.mqtt({})
        mqtt.mqtt(first)
        mqtt.mqtt(first)
        control.push(reading(CONTROL_W))
        for mode, source in sources.items():
            wait(f"{mode} baseline", lambda: source.at(BASELINE_W))
        assert not forbidden.points()
        check_count(MqttOutcome.INVALID_PAYLOAD, 1)
        print("PASS broker ACL and malformed payload rejection")
    finally:
        api("DELETE", forbidden.path, actor=forbidden.actor, headers=key())
    endpoints.run(endpoints.stop())
    perform(FixtureAction.RESTART_BROKER)
    time.sleep(STALE_SECONDS)
    wait("resubscribed", subscribed)
    before = {mode: src.points() for mode, src in sources.items()}
    assert len(before[Protocol.REST]) == EXPECTED_REST_BASELINE_COUNT
    assert len(before[Protocol.MQTT]) == 1
    assert len(before[Protocol.HTTP_POLLING]) == 1
    confirmed = {mode: src.confirmed() for mode, src in sources.items()}
    control.push(reading(CONTROL_W))
    assert rest.push(first)["duplicateCount"] == 1
    mqtt.mqtt(first)
    time.sleep(STALE_SECONDS)
    check_count(MqttOutcome.DUPLICATE, EXPECTED_MQTT_DUPLICATES)
    for mode, source in sources.items():
        assert source.points() == before[mode], mode
        assert source.confirmed() == confirmed[mode], mode
        assert all(point["value"] == BASELINE_W for point in before[mode]), mode
    for mode, points in before.items():
        last = max(datetime.fromisoformat(point["timestamp"]) for point in points)
        assert confirmed[mode] == last, mode
        assert (datetime.now(timezone.utc) - last).total_seconds() >= STALE_SECONDS, mode
    assert len(control.points()) == EXPECTED_CONTROL_COUNT
    print("PASS outage, replay and second account")
    late = reading(BASELINE_W)
    late_time = confirmed[Protocol.REST] - timedelta(seconds=STALE_SECONDS)
    late["timestamp"] = late_time.isoformat()
    assert rest.push(late)["acceptedCount"] == 1
    wait("persisted late sample", lambda: any(
        datetime.fromisoformat(point["timestamp"]) == late_time for point in rest.points()))
    assert rest.confirmed() == confirmed[Protocol.REST]
    endpoints.run(endpoints.start(BASELINE_W))
    rest.push(reading(BASELINE_W))
    mqtt.mqtt(reading(BASELINE_W))
    for mode, source in sources.items():
        wait(f"{mode} same value with newer time", lambda: source.confirmed() > confirmed[mode])
        assert all(point["value"] == BASELINE_W for point in source.points())
        confirmed[mode] = source.confirmed()
    perform(FixtureAction.STOP_SUBSCRIBER)
    queued = reading(RECOVERED_W)
    queued["timestamp"] = datetime.now(timezone.utc).isoformat(timespec="milliseconds")
    mqtt.mqtt(queued)
    assert mqtt.confirmed() == confirmed[Protocol.MQTT]
    perform(FixtureAction.START_SUBSCRIBER)
    wait("persistent subscriber session", subscribed)
    wait("offline MQTT delivery before any republication", lambda: mqtt.at(RECOVERED_W))
    mqtt.mqtt(queued)
    endpoints.run(endpoints.set_power(RECOVERED_W))
    rest.push(reading(RECOVERED_W))
    for mode, source in sources.items():
        wait(f"{mode} recovery", lambda: source.at(RECOVERED_W))
        assert source.confirmed() > confirmed[mode], mode
    print("PASS persisted clocks across replay and recovery")
    endpoints.run(endpoints.set_power(SPIKE_W))
    rest.push(reading(SPIKE_W))
    mqtt.mqtt(reading(SPIKE_W))
    for mode, source in sources.items():
        wait(f"{mode} chart", lambda: source.at(SPIKE_W))
    print("Chart evidence", {mode.value: len(source.points()) for mode, source in sources.items()})
    for mode, source in sources.items():
        wait(f"{mode} rule and delivery", lambda: source.delivered(endpoints.web.receipts))
        series = source.points()
        assert {point["value"] for point in series} == {BASELINE_W, RECOVERED_W, SPIKE_W}, mode
        print(json.dumps({"protocol": mode, "device": source.device, "count": len(series),
                          "latest": max(point["timestamp"] for point in series),
                          "watts": SPIKE_W, "staleSeconds": STALE_SECONDS, "deliveries": 1}))
    recovered = [p for p in mqtt.points() if p["value"] == RECOVERED_W]
    assert len(recovered) == 1
    assert datetime.fromisoformat(recovered[0]["timestamp"]) == datetime.fromisoformat(queued["timestamp"])
    check_count(MqttOutcome.DUPLICATE, 1)
    print("PASS queued timestamp and duplicate after subscriber restart")
    control_points = control.points()
    assert len(control_points) == EXPECTED_CONTROL_COUNT
    assert all(point["value"] == CONTROL_W for point in control_points)
    # Built-in analytics can also alert on the same spike.
    owners = {source.channel: source for source in sources.values()}
    expected_rules = {source.rule_id for source in sources.values()}
    for receipt in endpoints.web.receipts:
        owner = owners[receipt["channelId"]]
        assert receipt["deviceId"] == owner.device
        assert receipt["accountId"] == owner.actor["account"]
        if receipt.get("ruleId") in expected_rules:
            assert receipt["ruleId"] == owner.rule_id
    assert all(src.delivered(endpoints.web.receipts) for src in sources.values())
    print("PASS webhook ownership and one delivery per test rule")
    assert not endpoints.unexpected_operation.is_set()


def subscribed():
    try:
        with urlopen(f"http://{os.environ['SUBSCRIBER']}:{INGESTION_PORT}/actuator/metrics/voltcanary.ingestion.mqtt.subscribed",
                     timeout=POLL_TIMEOUT_SECONDS) as response:
            return json.load(response)["measurements"][0]["value"] == 1
    except OSError:
        return False


def main():
    logging.basicConfig(level=logging.CRITICAL)
    accounts = json.loads(sys.stdin.readline())
    wait("authenticated subscriber", subscribed)
    endpoints = Fixtures()
    endpoints.run(endpoints.start(BASELINE_W))
    sources = {}
    control = Source(session(), Protocol.REST, "-control")
    invalid = {
        Protocol.MODBUS_TCP: (CONFIG[Protocol.MODBUS_TCP][0], {"registers": [
            *CONFIG[Protocol.MODBUS_TCP][1]["registers"], {"metric": "voltageV", "address": INVALID_REGISTER}]}),
        Protocol.OPC_UA: (CONFIG[Protocol.OPC_UA][0], {"nodes": [
            *CONFIG[Protocol.OPC_UA][1]["nodes"], {"metric": "voltageV", "nodeId": "ns=2;s=Missing"}]}),
    }
    try:
        for mode in Protocol:
            source = Source(accounts[mode], mode, config=invalid.get(mode))
            sources[mode] = source
            source.rule()
            print("READY", mode)
        fallback = Source(control.actor, Protocol.HTTP_POLLING, "-untimed", (
            {**POLL, "url": HTTP_ROOT + "/power"}, {"timestampPath": "missingTimestamp"}))
        try:
            wait("untimed frozen response repeated", lambda: len(fallback.points()) > 1)
            snapshot = fallback.freshness()
            assert snapshot.get("lastStoredReceiptAt")
            assert not snapshot.get("lastDeviceObservationAt")
            assert not snapshot.get("lastServerObservationAt")
            assert not snapshot.get("lastPollAt")
            print("PASS receipt without device freshness")
        finally:
            api("DELETE", fallback.path, actor=fallback.actor, headers=key())
        exercise(sources, control, endpoints)
    finally:
        for source in [control, *sources.values()]:
            api("DELETE", source.path, actor=source.actor, headers=key())
            if hasattr(source, "rule_id"):
                api("POST", f"{RULES}/{source.rule_id}/disable", actor=source.actor, headers=key())
            if hasattr(source, "channel"):
                api("POST", f"{CHANNELS}/{source.channel}/disable", actor=source.actor, headers=key())


if __name__ == "__main__":
    main()
