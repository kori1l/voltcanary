# Local Kubernetes

This document describes the current local Kubernetes setup used for VoltCanary
on Docker Desktop.

The local manifests live under `deploy/k8s`. The active entrypoint is:

```powershell
pwsh -NoProfile -File scripts/render-local-k8s.ps1 | kubectl apply -f -
```

The local overlay is intentionally development-oriented. Java, Python, and
frontend pods use official `maven`, `python`, and `node` images and mount the
local source tree from the Windows host. This keeps the workflow close to the
current Docker Compose setup and avoids building production images for every
service during early development.

## Prerequisites

- Docker Desktop with Kubernetes enabled, or a compatible local cluster.
- `kubectl` configured for the target cluster.
- A local checkout of the repository, at any absolute path.

Render the local manifests with `scripts/render-local-k8s.ps1`. It derives source
mounts from the checkout location. Windows paths are translated to the Docker
Desktop VM mount automatically; Linux/native clusters use `-PathStyle Native`.
The tracked overlay contains workspace placeholders and must go through this
renderer before applying it.

```powershell
pwsh -NoProfile -File scripts/render-local-k8s.ps1 -WorkspaceRoot C:/work/voltcanary
```

The renderer only produces YAML. It does not contact the Kubernetes API or apply
resources. `-PathsOnly` prints the resolved mount paths without invoking kubectl.

## Start The Stack

```powershell
pwsh -NoProfile -File scripts/render-local-k8s.ps1 | kubectl apply -f -
kubectl get pods -n voltcanary -w
```

The first startup can take several minutes. Java pods run Maven inside the
container, download dependencies, build the target service, and then start
Spring Boot.

## Current Workloads

The application namespace is `voltcanary`.

Stateless workloads run as Kubernetes `Deployment` resources:

| Workload | Replicas | Autoscaling |
| --- | ---: | --- |
| `frontend` | 2 | HPA 2-4 pods, CPU target 70% |
| `api-gateway` | 2 | HPA 2-4 pods, CPU target 70% |
| `identity-service` | 2 | HPA 2-4 pods, CPU target 70% |
| `device-service` | 2 | HPA 2-4 pods, CPU target 70% |
| `ingestion-service` | 2 | HPA 2-4 pods, CPU target 70% |
| `telemetry-service` | 2 | HPA 2-4 pods, CPU target 70% |
| `analytics-service` | 2 | HPA 2-4 pods, CPU target 70% |
| `alert-service` | 2 | HPA 2-4 pods, CPU target 70% |
| `simulator-service` | 2 | HPA 2-4 pods, CPU target 70% |
| `ai-agent-service` | 2 | HPA 2-4 pods, CPU target 70% |
| `ml-service` | 2 | HPA 2-4 pods, CPU target 70% |

Stateful infrastructure currently runs as single-replica `StatefulSet`
resources:

| Workload | Role |
| --- | --- |
| `postgres` | business data |
| `timescaledb` | telemetry time-series data |
| `redis` | cache and latest values |
| `redpanda` | Kafka-compatible event broker |
| `minio` | object storage for uploads, model artifacts, reports, and exports |

The local setup also includes one-time initialization jobs:

- `redpanda-init`: creates Kafka topics.
- `minio-init`: creates required MinIO buckets, including `model-artifacts`
  for ML-service model and feature artifacts.

## High Availability Settings

The local overlay adds production-like controls for stateless services:

- `replicas: 2`
- `HorizontalPodAutoscaler` with `minReplicas: 2`, `maxReplicas: 4`
- `PodDisruptionBudget` with `maxUnavailable: 1`
- resource requests and limits
- rolling updates with `maxUnavailable: 1`, `maxSurge: 0`
- topology spread constraints by node hostname

This improves pod-level resilience, rolling restart behavior, and autoscaling
behavior. It does not provide full production high availability on Docker
Desktop because the local cluster has one node. If that node fails, all pods
fail with it.

Stateful services are not simply scaled to multiple replicas. PostgreSQL,
TimescaleDB, Redis, MinIO, and Redpanda need their own clustered configuration
or operators to become truly highly available.

## Port Forwarding

The Kubernetes services are internal `ClusterIP` services. Use port-forwarding
for local browser access.

Frontend:

```powershell
kubectl -n voltcanary port-forward svc/frontend 3000:3000
```

API Gateway:

```powershell
kubectl -n voltcanary port-forward svc/api-gateway 8080:8080
```

MinIO console:

```powershell
kubectl -n voltcanary port-forward svc/minio 9001:9001
```

Redpanda admin:

```powershell
kubectl -n voltcanary port-forward svc/redpanda 9644:9644
```

## Health Checks

```powershell
kubectl get deploy,hpa,pdb,pods -n voltcanary
kubectl top nodes
kubectl top pods -n voltcanary
```

From the host after port-forwarding:

```powershell
Invoke-WebRequest -UseBasicParsing http://localhost:8080/actuator/health
Invoke-WebRequest -UseBasicParsing http://localhost:3000/index.html
```

ML-service readiness uses `GET /health/artifacts`. The local Kubernetes overlay
sets `ML_RUNTIME_PROFILE=kubernetes` and `ML_ARTIFACT_STORE=s3`, so readiness
fails until MinIO is reachable and the `model-artifacts` bucket can be checked.

## Useful Commands

```powershell
kubectl get all -n voltcanary
kubectl logs -n voltcanary deploy/api-gateway -f
kubectl logs -n voltcanary deploy/identity-service -f
kubectl describe pod -n voltcanary <pod-name>
```

Restart one app:

```powershell
kubectl rollout restart deployment/frontend -n voltcanary
kubectl rollout restart deployment/api-gateway -n voltcanary
```

Scale a stateless service manually:

```powershell
kubectl scale deployment api-gateway -n voltcanary --replicas=3
```

If HPA is enabled, it may later move the deployment back inside its configured
range.

Delete the local stack:

```powershell
kubectl delete -k deploy/k8s/overlays/local
```

PVC data may remain if the cluster keeps persistent volumes. To fully reset
local data:

```powershell
kubectl delete pvc --all -n voltcanary
```

## Monitoring And Dashboard

Kubernetes Dashboard runs in the `kubernetes-dashboard` namespace.

```powershell
kubectl -n kubernetes-dashboard port-forward svc/kubernetes-dashboard-kong-proxy 8443:443
kubectl -n kubernetes-dashboard create token admin-user
```

Dashboard URL:

```text
https://localhost:8443
```

Grafana runs in the `monitoring` namespace.

```powershell
kubectl -n monitoring port-forward svc/monitoring-grafana 3001:80
```

Grafana URL:

```text
http://localhost:3001
```

Default local credentials:

```text
admin / admin
```

Logs are collected by Promtail and stored in Loki. In Grafana, open Explore,
select the Loki datasource, and query:

```logql
{namespace="voltcanary"}
```

## Private dashboard domain

`dashboard-service` listens on8089 with Flyway database `voltcanary_dashboard`.
Kustomize includes its source runtime, local backend hostPath and a one-shot
`dashboard-database-init-v1` Job, which also creates the database for an existing
PostgreSQL volume. The normal fresh PostgreSQL init includes it as well. Readiness
includes the database; identity/device outages fail ownership requests closed.

Compose: run the idempotent database initializer, then start dashboard-service
and gateway. If the existing stack dependencies are healthy, these commands can
target only the changed services:

```powershell
docker compose --profile app run --rm --no-deps postgres-database-init
docker compose --profile app up -d --no-deps dashboard-service api-gateway
powershell -ExecutionPolicy Bypass -File scripts/dashboard-domain-smoke.ps1
```

The smoke creates two isolated local test users and retains only a sanitized
ignored summary; it never writes credentials/tokens. Config keys are documented
in `.env.example`. Dashboard metrics are added to the Compose Prometheus targets.

The formerly placeholder Helm chart now has an opt-in dashboard Deployment,
Service and local database Job. It is not a complete-stack chart. Its local
values assume existing `voltcanary-config`/`voltcanary-secrets`, PostgreSQL and
identity/device services; sourceRuntime uses the local backend mount. Do not
install these resources over the same Kustomize-managed dashboard resources.
For an immutable service image, supply dashboard.image and disable sourceRuntime;
database provisioning and shared dependencies remain external responsibilities.

```powershell
helm lint deploy/helm/voltcanary -f deploy/helm/voltcanary/values-local.yaml
helm template voltcanary deploy/helm/voltcanary -n voltcanary -f deploy/helm/voltcanary/values-local.yaml
kubectl kustomize deploy/k8s/overlays/local
```

Compose runtime health and real-JWT public-route smoke pass; Kustomize rendering
and Helm lint/template pass. A Kubernetes/Helm cluster rollout has not been run
for this change; these are manifest checks, not cluster readiness evidence.
