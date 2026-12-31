# Observability

VoltCanary uses Prometheus, Grafana, Loki, Promtail, and Kubernetes metrics to
observe the local Kubernetes deployment.

## Goals

Observability should answer these questions:

- Are all services running and ready?
- Is a rollout stuck?
- Which pods are consuming CPU or memory?
- Are frontend requests reaching the API Gateway?
- Are API Gateway calls reaching backend services?
- Are Kafka consumers assigned to partitions?
- Are alerts and analytics events being produced?
- Where can logs for a specific service or namespace be inspected?

## Components

| Component | Namespace | Responsibility |
| --- | --- | --- |
| Prometheus | `monitoring` | collects and stores metrics |
| Grafana | `monitoring` | dashboards and Explore UI |
| Alertmanager | `monitoring` | receives Prometheus alerts |
| kube-state-metrics | `monitoring` | exposes Kubernetes object state |
| node-exporter | `monitoring` | exposes node metrics |
| Metrics Server | `kube-system` | provides metrics for `kubectl top` and HPA |
| Loki | `monitoring` | stores logs |
| Promtail | `monitoring` | ships pod logs to Loki |
| Kubernetes Dashboard | `kubernetes-dashboard` | Kubernetes web UI |

## Metrics

Metrics Server is required for:

- `kubectl top nodes`
- `kubectl top pods`
- CPU-based HorizontalPodAutoscaler decisions

Useful commands:

```powershell
kubectl top nodes
kubectl top pods -n voltcanary
kubectl get hpa -n voltcanary
```

Prometheus is installed through `kube-prometheus-stack`. It collects cluster
metrics, Kubernetes object metrics, node metrics, and metrics from the
monitoring stack.

For the local Docker Compose stack, `docker-compose.yml` starts Prometheus,
Grafana, Loki, Promtail and the following Prometheus scrape targets when the
`observability` profile is enabled:

Start infrastructure and monitoring together with
`docker compose --profile infra --profile observability up -d`; exporters need
the database services even if their containers were started previously.
cAdvisor is exposed on `127.0.0.1:8091` by default (`CADVISOR_PORT`), separately
from dashboard-service on port 8089.

| Job | Target | Purpose |
| --- | --- | --- |
| `voltcanary-apps` | Java service `/actuator/prometheus` endpoints | application counters, gauges, summaries and histogram buckets |
| `redpanda` | `redpanda:9644/public_metrics` | Kafka broker and consumer-group observations |
| `postgres` | `postgres-exporter:9187` | service PostgreSQL resource observations |
| `timescaledb` | `timescaledb-exporter:9187` | telemetry database resource observations |
| `cadvisor` | `cadvisor:8080` | container CPU, memory and filesystem observations |

Capacity evidence runs also write `observability-inventory.json` through
`scripts/load-tests/run.ps1 -RunnerPhase prepare`. That inventory records the
current ingestion/telemetry meters, histogram bucket configuration, scrape jobs
and the PromQL queries used by the load-test report. Confirm the exact Redpanda
consumer-lag series names from a live scrape before treating lag queries as
claim evidence.

Useful capacity PromQL patterns:

```promql
histogram_quantile(0.95, sum(rate(voltcanary_ingestion_processing_seconds_bucket[5m])) by (le))
histogram_quantile(0.95, sum(rate(voltcanary_telemetry_processing_seconds_bucket[5m])) by (le))
sum(telemetry_outbox_depth) by (status)
sum by (group, topic) (redpanda_kafka_consumer_group_latest_offset - redpanda_kafka_consumer_group_committed_offset)
pg_stat_database_numbackends
sum(rate(container_cpu_usage_seconds_total{name!=""}[5m])) by (container_label_com_docker_compose_service)
container_memory_working_set_bytes{name!=""}
```

## Logs

Application logs are written to stdout/stderr by the containers. Promtail
collects pod logs and sends them to Loki.

In Grafana:

1. Open `http://localhost:3001`.
2. Go to Explore.
3. Select the `Loki` datasource.
4. Query all application logs:

```logql
{namespace="voltcanary"}
```

Query one service:

```logql
{namespace="voltcanary", app="api-gateway"}
```

Query monitoring logs:

```logql
{namespace="monitoring"}
```

## Kubernetes Dashboard

Dashboard URL after port-forwarding:

```text
https://localhost:8443
```

Start port-forwarding:

```powershell
kubectl -n kubernetes-dashboard port-forward svc/kubernetes-dashboard-kong-proxy 8443:443
```

Generate a login token:

```powershell
kubectl -n kubernetes-dashboard create token admin-user
```

The local `admin-user` service account is intended only for local development.
It has broad permissions and must not be copied to production.

## Grafana

Grafana URL after port-forwarding:

```text
http://localhost:3001
```

Start port-forwarding:

```powershell
kubectl -n monitoring port-forward svc/monitoring-grafana 3001:80
```

Default local credentials:

```text
admin / admin
```

Configured datasources:

- Prometheus
- Loki

## Application Health

Java services expose Spring Boot Actuator health endpoints:

```text
/actuator/health
/actuator/health/readiness
/actuator/health/liveness
```

ML service exposes:

```text
/health
```

Frontend readiness checks use:

```text
/index.html
```

## Rollout Diagnostics

Common commands:

```powershell
kubectl get deploy,pods -n voltcanary
kubectl describe pod -n voltcanary <pod-name>
kubectl logs -n voltcanary deploy/api-gateway --tail=100
kubectl get events -n voltcanary --sort-by=.lastTimestamp
```

If a local rollout appears stuck, check:

- startup probe failures while Maven downloads dependencies
- memory pressure on Docker Desktop
- missing CPU requests for HPA
- broken port-forward sessions after pods are replaced

## Analytics Job Metrics

The `analytics.jobs.completed` counter uses the `status` tag consistently for
completed, skipped and failed jobs. Failure exception classes appear in the
sanitized job failure log; adding a different tag set to failed outcomes would
cause Prometheus to reject those series.

The optional `voltcanary.assistant.boundary` observation also initializes its
`operation` and `outcome` tags before start. Both successful and rejected calls
remain visible in the same Prometheus timer without changing dispatch behavior.

## Current Limitations

- Distributed tracing is not configured yet.
- Application-specific Grafana dashboards are still minimal.
- Prometheus evaluates the rules in
  [alerts.yml](../../../deploy/docker-compose/observability/alerts.yml) and shows them on its
  Alerts page. No Alertmanager is deployed, so nobody is notified yet.
- Logs are collected locally; retention and object storage sizing are not
  production-tuned.
