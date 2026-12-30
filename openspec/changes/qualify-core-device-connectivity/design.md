# Verify the four launch protocols

Exercise existing ingestion, mapping, device status, alert and operator diagnostics on the release build. Treat transport replacement as an independent decision.

Use controlled endpoints and known timestamped readings for HTTP, MQTT, Modbus TCP and OPC UA. Verify identity, units, freshness and mapping at storage and UI. Record the tested connection direction and supported security modes. Keep private equipment behind approved connectivity. No inbound public exposure of industrial endpoints.

Document options for customer gateway forwarding, managed private connectivity and a future outbound collector. Record who provisions access and test the selected route for the pilot.

## Starting points

Trace [ingestion](../../../docs/current/api/ingestion-api.md), [connector operations](../../../docs/current/operations/ingestion-connectors.md) and [MQTT](../../../docs/current/integrations/mqtt-ingestion.md). Locate HttpTelemetryAdapter, HttpPollingTelemetryAdapter, MqttIngress, ModbusTcpTelemetryAdapter and OpcUaTelemetryAdapter.

## Decisions and dependencies

Reject unsupported settings before activation and repeat validation in the runtime. Keep private keys in operator-controlled storage. Use source-scoped references and enforce endpoint identity. Separate OPC UA application credentials, server trust and user identity. Match security mode and policy together. Resolve browse paths uniquely before enabling monitored items. Reopen on credential rotation and reject expired or untrusted material.

Each MQTT broker owns a session, credentials, TLS context, source scope, readiness and retry state. Enforce publisher ACLs. Treat retained snapshots separately from live readings. Verify broker state loss independently of subscriber downtime. No subscriber can reconstruct messages discarded by the broker.

Bound HTTP responses while reading and support a configured POST body. Use a monotonic Modbus deadline across connect and all reads. Reject duplicate metrics, fractional or overflowing addresses and unsupported credentials. Keep industrial routes private.

Track connectivity, receipt and confirmed observation independently. A missing instrument clock cannot prove new device activity. Keep fallback samples distinguishable from confirmed observations. Use failure injection and stored evidence per mode on local endpoints, without a capacity campaign.

Use existing transport first. Record which push and polling modes are supported. Test only controlled equipment or local protocol fixtures. Enforce approved network routes and tenant limits. A mock-only adapter test cannot qualify a release. Capture the build, endpoint class, mapping, clock source and expected stale window.

## Repeatable acceptance example

Publish distinct known values for two accounts with overlapping field labels. Stop one source beyond its configured freshness window, resume with a new value and compare persisted readings, chart and alert timestamps. Run this separately per supported mode.

Use the [execution rules](../README.md#execution) and map each result to the scenario and task ID.

## Architecture review and proposed corrections

The table records the pre-change source review. See [qualification results](tasks.md) for actual runtime findings and acceptance.

### Implementation boundaries

Preserve ConnectorRuntimeState and the existing telemetry quality flags. Apply the existing periodic, sparse and manual freshness policies at their owning consumers. The fixture tests a periodic series and checks observation age at the chart API. It creates no second source status or evaluation service. Capture provenance and coverage remain with [capture quality](../configure-quality-aware-event-streams/proposal.md). Transport replacement and asynchronous admission remain with [Netty](../adopt-netty-multiprotocol-ingestion/proposal.md).

The first joint session exposed an AbstractMethodError in Milo 0.6.16. Modbus TCP 2.1.6 brought the 1.x channel FSM while the old Milo transport expected 0.9. Upgrading the Milo SDK to 1.2.0 and managing netty-channel-fsm 1.0.4 keeps both protocol clients on one compatible interface. Verify them in the same JVM. Each monitored item must succeed before the bounded setup buffer can release initial values. Transfer failure or an expired watchdog returns the subscription to the existing supervisor. An uncertain value must not pass as a successful measurement.

Keep the application acknowledgement and the MQTT delivery acknowledgement separate. The broker retains a stable QoS 1 session. An exact retry after an ambiguous HTTP response uses the original payload and timestamp. Preserve existing ingestion reservations and public HTTP batch counts. See [operational limits and fixture matrix](../../../docs/current/operations/ingestion-connectors.md#local-connectivity-qualification).

### Keep the existing boundaries

HTTP push and MQTT share IngressOrchestrator. Polls and subscriptions enter the same DefaultTelemetryIngestionPipeline. Preserve its source resolution, quota checks, normalization and idempotency. ConnectorSupervisor already separates heartbeat and work pools, checks lease ownership before forwarding and drops old subscription generations. Keep those checks during recovery. MQTT uses a process-wide broker client outside this supervisor. Do not create a second connector scheduler or assume that the polling lease covers MQTT.

TelemetryIdentity excludes event ID, receipt time and correlation ID from its key. Preserve this for retries with stable observation time and content. A new poll time changes the key. Comparing metric values alone would discard valid repeated measurements. Transport replacement cannot supply a missing device timestamp.

### Findings and independent tests

| Priority and owner | Evidence in ingestion-service | Proposed decision and test |
| --- | --- | --- |
| First · MQTT session | MqttIngress.start enables clean sessions and automatic reconnect. The only explicit subscribe runs at startup. The options contain no explicit broker credentials. MqttTopicResolver extracts a source ID from a topic. | Establish the supported authenticated broker profile and enforce publisher rights per source at the broker. Verify a denied cross-account publish with a real broker. On every connection generation require confirmed subscription before readiness. Test a broker restart that clears sessions, a denied subscription and a new message after recovery. Count active consumers and deliveries. |
| First · MQTT outcomes | MqttIngress.messageArrived records accepted after every normal return, including duplicates. It catches pipeline exceptions and returns normally. | Use a typed outcome from the pipeline for metrics. Test terminal invalid input separately from temporary publication failure. Observe actual broker acknowledgements and redelivery at the configured QoS. If retry is required, prove durable session and acknowledgement behavior before promising recovery across disconnect. Resubscription alone cannot recover the gap. |
| First · OPC UA | MiloOpcUaClientOperations.subscribe waits for item creation but discards individual results. handleValue rejects bad status and passes other values without quality. OpcUaTelemetryAdapter substitutes receipt time when selected source or server time is missing. | Require successful creation of every configured item before releasing callbacks. On partial setup close the session, discard pending callbacks and report the failed mapping through the existing supervisor. Test one valid and one invalid node, uncertain quality, missing time and a delayed callback after replacement. Keep uncertain samples out of confirmed fresh evidence. Whole-source rejection sacrifices availability of valid nodes in exchange for explicit completeness. |
| First · HTTP | IngressOrchestrator handles per-item pipeline rejections after dispatch. Filtered items count as acknowledged per the API. HttpPollingResponseMapper uses receipt time for missing or null timestamps. | Preserve the public counts. Test a mixed batch, a request rejected before the loop and an exact retry. For polling compare a frozen response with a source timestamp against the same response without one. Only the first can prove device observation age. |
| Next · Modbus TCP | DigitalPetriModbusTcpClientOperations opens a client per poll and reads sequentially with individual timeouts. ModbusTcpTelemetryAdapter takes its poll clock before I/O and emits the mapped group together. | Keep read-only grouped publication. Delay the last request and check that no partial group escapes. Measure total elapsed time and progress of a healthy sibling. If the poll exceeds its budget, cap all remaining I/O by one monotonic deadline and close on expiry. Preserve poll start separately from completion. Defer pooling until the connection cost is measured. |

### Separate availability from observation freshness

1. The adapter owns transport state, actual clock origin and protocol quality. ConnectorSupervisor.running can follow a duplicate poll or an established subscription with no new value. A healthy session proves connectivity only. A quiet change-only subscription needs a separate liveness signal.
2. The pipeline owns admission. SourceUsageRecorder runs before deduplication and also for filtered input. Publication can be disabled. Keep usage and the existing HTTP acknowledgement contract separate from evidence of storage. Use the existing idempotency reservation and verify the configured retention window in each replay test.
3. For qualification, read back persisted samples from telemetry-service by account, device, source and metric. Track the greatest eligible observation time per key within the tested mapping revision. Advance only on a newer persisted live sample with valid quality and a supported clock. Exclude historical imports, future times outside policy, failed writes and replays. A correction at the same timestamp can change the value without extending freshness. A late sample still outside the freshness window cannot end an outage.
4. Record device time, server time, poll time and receipt fallback distinctly. A successful read can establish when the platform sampled a register. It cannot establish when the device last changed. If the original clock cannot be established, report device age as unknown. Start with fixture evidence. If runtime consumers cannot distinguish these cases, align typed provenance with [capture quality](../configure-quality-aware-event-streams/proposal.md) and update the owning event and API contracts before changing the wire format.

### Rollout and decision criteria

Use one isolated scenario per mode with an independent expected series and configured freshness window. Record the build, mapping revision, clock, retry budget and deduplication horizon. Keep the second account sending while the first is disconnected. After expiry replay the original timestamped sample, then send a later sample with the same value, then a distinct value crossing the rule threshold. Check storage after each step. For poll-only clocks test a failed read followed by a successful read instead of claiming source replay detection.

Tasks 1.1–1.2 establish fixtures and expected outcomes. In 2.1–3.2 reproduce each failure before changing its owner and rerun the same case. Separate adapter checks from real endpoint results. In 4.1 compare persisted times, chart gaps, rule transitions and controlled delivery on the integrated build. Require no cross-account records or duplicate effects. Keep each failed or unobservable mode open. No console edits or Netty migration are prerequisites for the independent checks.
