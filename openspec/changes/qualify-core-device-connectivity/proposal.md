# Verify the four launch protocols

## Why

The launch needs repeatable evidence for actual data flow and recovery across all four supported protocols.

## What Changes

- Each of HTTP, MQTT, Modbus TCP and OPC UA will independently demonstrate correctly attributed live data and a triggered rule on the candidate build.
- Each path will expose stale data and resume correctly after reconnection.
- Validate executable configurations before activation. Resolve endpoint and credential references within the source grant. Qualify OPC UA application and user certificates, MQTT broker isolation and TLS, bounded HTTP and Modbus polling, and explicit clock provenance.

## Impact

Exercise existing ingestion, mapping, device status, alert and operator diagnostics on the release build. Treat transport replacement as an independent decision. See [launch dependencies](../README.md#commercial-launch).
