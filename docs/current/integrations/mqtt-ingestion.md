# MQTT Ingestion

MQTT is implemented as an optional adapter inside `ingestion-service`, not a separate business service.

Topic convention:

```text
voltcanary/sources/{sourceId}/telemetry
```

The adapter parses the topic, maps JSON payload to `IncomingTelemetryMessage(protocol=MQTT)`, and calls the same `TelemetryIngestionPipeline` used by HTTP.

Publish exactly four topic levels. The adapter rejects trailing separators,
wildcards and source IDs with leading or trailing whitespace. Send one UTF-8
JSON object with an ISO instant and a nonempty `metrics` object. Repeated JSON
keys, extra documents and malformed UTF-8 count as `invalid_payload`.

Use a dedicated subscriber identity. Configure `INGESTION_MQTT_USERNAME` and
`INGESTION_MQTT_PASSWORD` together via secret injection. Both empty selects the
local anonymous profile. Grant the reader access to the configured filter and
grant each writer only its own exact source topic. The external source ID in a
topic identifies a source, it does not authenticate the publisher. Use a
trusted TLS broker endpoint outside isolated local fixtures.

Give each logical subscriber a stable, unique `INGESTION_MQTT_CLIENT_ID`.
One subscriber should own each filter. Changing a persistent subscriber's
filter requires retiring its previous broker session to remove old grants and
queued messages. Separate subscriptions with overlapping filters receive copies.

The client requests a persistent session and QoS 1, checks SUBACK on every
connection and retries on its dedicated session thread. The default retry
interval is 5 seconds and the connection timeout is 10 seconds. Configure
`app.ingestion.mqtt.reconnect-interval` and `connection-timeout` as durations.
Monitor `voltcanary.ingestion.mqtt.subscribed` separately from
`voltcanary.ingestion.mqtt.messages` outcomes. Duplicates and policy-filtered
messages have separate counts. Invalid topics, malformed payloads and permanent
request rejections terminate that delivery. Temporary publication failures,
server errors and throttling escape the callback so the broker can redeliver.
Persistent failure can delay other messages on the same subscriber.

Use QoS 1 publishers and broker session retention for retry. Neither QoS 0 nor
broker state loss provides replay. Keep the original timestamp and payload on
retry and size the deduplication horizon for the maximum redelivery delay.
Test the authenticated fixture using the [connector guide](../operations/ingestion-connectors.md#local-connectivity-qualification).

## Broker ownership

Use the single broker settings only for one operator-managed namespace with
publisher ACLs. For customer brokers configure a named map. When the map is
nonempty only its entries run. Each requires a distinct client ID, account ID
and nonempty set of external source IDs. No source can belong to two entries.
The adapter checks the topic against that set. The registry checks ownership
against the configured account, independently of the payload.

```yaml
app:
  ingestion:
    mqtt:
      enabled: true
      brokers:
        east:
          broker-url: ssl://east.example:8883
          client-id: subscriber-east
          account-id: 11111111-1111-1111-1111-111111111111
          source-ids: [meter-east]
          trust-list: /run/secrets/east-ca.pem
          client-certificate: /run/secrets/east-client.pem
          private-key: /run/secrets/east-key.pem
        west:
          broker-url: ssl://west.example:8883
          client-id: subscriber-west
          account-id: 22222222-2222-2222-2222-222222222222
          source-ids: [meter-west]
          username: ${WEST_MQTT_USERNAME}
          password: ${WEST_MQTT_PASSWORD}
```

Each TLS session checks the broker hostname. Omit the trust bundle to use
JVM roots. Mount the PEM client chain and PKCS#8 RSA key together for mutual
TLS. The subscriber reloads files on connection. The `broker` metric tag
identifies the affected session. A retained snapshot delivered when subscribing
is counted as `retained_ignored` and skipped. Live publications still require
the original observation timestamp. Keep the broker's session store durable
for offline delivery. Reconnecting after broker data loss only restores
delivery of subsequent messages.

Run `python scripts/connectivity/secure_mqtt.py` with Python, cryptography,
Docker and Maven available. This starts two temporary Mosquitto containers
on loopback, a listener that denies subscriptions and a test ingestion
pipeline. The script restarts only its first broker and removes both
containers on exit. Warnings for the denied session are expected.

Enable locally:

```bash
INGESTION_MQTT_ENABLED=true docker compose --profile app up ingestion-service simulator-service mosquitto
```

Payload:

```json
{
  "timestamp": "2026-05-19T12:30:00Z",
  "metrics": {
    "activePowerW": 120.5,
    "voltageV": 230.2
  }
}
```
