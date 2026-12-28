"""HSL public MQTT -> authenticated VoltCanary REST ingress, no simulation."""
import json
import logging
import os
import re
import signal
import time
from datetime import datetime, timezone
from pathlib import Path
from threading import Event
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen
from uuid import UUID

import paho.mqtt.client as mqtt
from buffer import LatestPositions
from mapping import map_position
from provisioning import MAX_BINDINGS, Provisioning, start_control

LOG = logging.getLogger("hsl")
STATUS_PATH = Path("/tmp/hsl-status.json")


def load_bindings(path, allow_empty=False):
    config = json.loads(Path(path).read_text(encoding="utf-8-sig"))
    vehicles = config.get("vehicles", [])
    if not (0 if allow_empty else 1) <= len(vehicles) <= MAX_BINDINGS:
        raise ValueError(f"Configure up to {MAX_BINDINGS} explicit bindings")
    bindings = {}
    owner_targets = set()
    device_targets = set()
    for item in vehicles:
        key = item["key"]
        mode = item.get("mode", "tram")
        identity = key if mode == "tram" else f"{mode}:{key}"
        owner_target = (item.get("accountId"), identity)
        device_target = (item["deviceId"], identity)
        if (mode not in ("tram", "bus") or not re.fullmatch(r"[0-9]{4}-[0-9]{5}", key)
                or owner_target in owner_targets or device_target in device_targets):
            raise ValueError("Invalid or duplicate vehicle identity")
        UUID(item["deviceId"])
        if item["sourceId"] != f"hsl-{mode}-" + key or not item.get("sourceToken"):
            raise ValueError("Invalid source binding")
        owner_targets.add(owner_target)
        device_targets.add(device_target)
        bindings.setdefault(identity, []).append(dict(item, mode=mode))
    return bindings


def delivery_queues(bindings, previous=None):
    previous = previous or {}
    queues = {}
    for key, targets in bindings.items():
        old = {binding["deviceId"]: (binding, mailbox)
               for binding, mailbox in previous.get(key, [])}
        queues[key] = []
        for binding in targets:
            existing = old.get(binding["deviceId"])
            queues[key].append(existing if existing and existing[0] == binding
                               else (binding, LatestPositions([key])))
    return queues


def offer_position(queues, point):
    if point is not None:
        for _, mailbox in queues.get(point.binding_key, []):
            mailbox.offer(point)


def deliver_positions(url, queues, now, stopped=None):
    accepted = 0
    for targets in queues.values():
        for binding, mailbox in targets:
            for point in mailbox.ready(now):
                if stopped is not None and stopped():
                    return accepted
                if forward(url, binding, point):
                    mailbox.acknowledge(point)
                    accepted += 1
    return accepted


def forward(url, binding, point):
    body = {"deviceId": binding["deviceId"], "sourceId": binding["sourceId"],
            "timestamp": point.timestamp.isoformat(), "metrics": point.metrics}
    request = Request(url, data=json.dumps(body, allow_nan=False).encode("utf-8"),
                      headers={"Content-Type": "application/json",
                               "Authorization": "Bearer " + binding["sourceToken"]}, method="POST")
    try:
        with urlopen(request, timeout=3) as response:
            return response.status == 202
    except HTTPError as error:
        # Do not log request headers, response bodies or credentials.
        LOG.warning("Ingress rejected %s: HTTP %s", point.key, error.code)
    except (URLError, TimeoutError, OSError):
        LOG.warning("Ingress unavailable for %s", point.key)
    return False


def run():
    config_path = os.environ.get("HSL_CONFIG_PATH", "/run/hsl/config.json")
    setup_enabled = os.environ.get("HSL_SETUP_ENABLED", "false").lower() == "true"
    if setup_enabled and not Path(config_path).exists():
        Path(config_path).parent.mkdir(parents=True, exist_ok=True)
        Path(config_path).write_text(json.dumps({"vehicles": []}), encoding="utf-8")
    bindings = load_bindings(config_path, allow_empty=True)
    control = None
    control = start_control(Provisioning(config_path, os.environ.get("HSL_DEVICE_URL", "http://device-service:8082"),
                                            os.environ.get("HSL_TELEMETRY_URL", "http://telemetry-service:8084")), allow_setup=setup_enabled)
    queues = delivery_queues(bindings)
    stop = Event()
    connected = Event()
    accepted = 0
    last_accepted = None
    url = os.environ.get("HSL_INGESTION_URL", "http://ingestion-service:8083/ingestion/readings")
    client = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2)
    client.tls_set()  # default trust store, certificate/hostname verification enabled
    client.reconnect_delay_set(min_delay=1, max_delay=30)

    def subscribe(targets):
        for binding, *_ in targets.values():
            operator, vehicle = binding["key"].split("-")
            client.subscribe(f"/hfp/v2/journey/ongoing/vp/{binding['mode']}/{operator}/{vehicle}/#", qos=0)

    def on_connect(client, userdata, flags, reason_code, properties):
        if reason_code.is_failure:
            LOG.warning("MQTT connection rejected")
            return
        connected.set()
        subscribe(bindings)
        LOG.info("Connected to HSL; following %s explicit vehicles", len(bindings))

    def on_disconnect(client, userdata, disconnect_flags, reason_code, properties):
        connected.clear()
        LOG.warning("HSL disconnected; waiting for MQTT reconnect")

    def on_message(client, userdata, message):
        offer_position(queues, map_position(message.topic, message.payload, retained=message.retain))

    client.on_connect = on_connect
    client.on_disconnect = on_disconnect
    client.on_message = on_message
    for event in (signal.SIGTERM, signal.SIGINT):
        signal.signal(event, lambda *_: stop.set())
    client.connect_async("mqtt.hsl.fi", 8883, keepalive=30)
    client.loop_start()
    LOG.info("Starting HSL live connector")
    try:
        while not stop.is_set():
            started = time.monotonic()
            current = load_bindings(config_path, allow_empty=True)
            if current != bindings:
                queues = delivery_queues(current, queues)
                bindings = current
                if connected.is_set():
                    subscribe(bindings)
            delivered = deliver_positions(url, queues, datetime.now(timezone.utc), stop.is_set)
            accepted += delivered
            if delivered:
                last_accepted = datetime.now(timezone.utc).isoformat()
            status = {"connected": connected.is_set(), "accepted": accepted,
                      "lastAcceptedAt": last_accepted, "heartbeat": time.time(),
                      "pending": sum(len(mailbox.ready(datetime.now(timezone.utc)))
                                     for targets in queues.values() for _, mailbox in targets)}
            temporary = STATUS_PATH.with_suffix(".tmp")
            temporary.write_text(json.dumps(status), encoding="utf-8")
            temporary.replace(STATUS_PATH)
            stop.wait(max(0, 5 - (time.monotonic() - started)))
    finally:
        if control:
            control.shutdown()
        client.disconnect()
        client.loop_stop()


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    run()
