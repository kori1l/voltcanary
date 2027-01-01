# VoltCanary

VoltCanary is a predictive IoT analytics platform for connected appliances and
small physical assets.

It collects telemetry from smart plugs and sensors, builds a baseline of normal
behavior, detects anomalies, calculates degradation risk, and provides users
with charts, alerts, forecasts, and maintenance recommendations.

## Core Idea

```text
Smart Plug / Sensor / CSV / MQTT
        ->
Ingestion Service
        ->
Kafka-compatible broker
        ->
Telemetry Service
        ->
Time-series storage
        ->
Analytics Service
        ->
ML Service
        ->
Risk Score / Forecast / Recommendation
        ->
User Dashboard
```

VoltCanary does not try to promise exact failure diagnosis from limited data.
It reports behavior changes, anomalies, confidence, and recommended checks.

## Tech Stack

- Java 21
- Spring Boot 4 and Spring AI 2
- Spring Cloud Gateway
- Spring Data JPA
- Spring Kafka
- PostgreSQL
- TimescaleDB
- Redis
- Redpanda / Kafka
- Python FastAPI
- React + TypeScript
- Vite
- Docker Compose
- Kubernetes
- Helm
- Prometheus + Grafana
- JUnit 5 + Testcontainers

## Toolchain Baselines

- Java 21
- Node.js 22.12.0 or newer within the Node 22 line
- npm 10 or newer
- Python 3.12

Local metadata and CI use these baselines. Older Node versions, including Node
14, are not supported.

## Project Status

Pre-production engineering MVP.

Current focus:

- keeping API, event, architecture, and OpenSpec contracts aligned
- hardening telemetry ingestion adapters and connector runtime behavior
- validating horizontal ingestion operation with shared Redis/Kafka state
- improving production deployment, operations, and verification readiness
- keeping ML predictions explainable and honest about confidence/fallback state

## Repository Structure

```text
voltcanary/
  docs/                 Architecture, ADRs, API docs, events, operations, flows
  backend/              Java Spring Boot monorepo modules
  ml-service/           Python FastAPI ML service
  frontend/             React + TypeScript web cabinet
  deploy/               Docker Compose, Kubernetes, Helm
  scripts/              Local setup and demo scripts
  test-data/            Demo telemetry samples
```

## Services

| Service | Runtime | Port | Path |
| --- | --- | ---: | --- |
| API Gateway | Java / Spring Cloud Gateway | 8080 | `backend/services/api-gateway` |
| Identity Service | Java / Spring Boot | 8081 | `backend/services/identity-service` |
| Device Service | Java / Spring Boot | 8082 | `backend/services/device-service` |
| Ingestion Service | Java / Spring Boot | 8083 | `backend/services/ingestion-service` |
| Telemetry Service | Java / Spring Boot | 8084 | `backend/services/telemetry-service` |
| Analytics Service | Java / Spring Boot | 8085 | `backend/services/analytics-service` |
| Alert Service | Java / Spring Boot | 8086 | `backend/services/alert-service` |
| Simulator Service | Java / Spring Boot | 8087 | `backend/services/simulator-service` |
| AI Agent Service | Java / Spring Boot | 8088 | `backend/services/ai-agent-service` |
| Dashboard Service | Java / Spring Boot, JDBC | 8089 | `backend/services/dashboard-service` |
| ML Service | Python / FastAPI | 8090 | `ml-service` |
| Frontend | React / Vite | 3000 | `frontend` |

## Backend

Java services are managed from the Maven parent at `backend/pom.xml`.

```bash
cd backend
mvn test
```

Every Java service exposes:

- `GET /actuator/health`
- `GET /internal/ping`

Run API Gateway:

```bash
cd backend
mvn -pl services/api-gateway spring-boot:run -Dspring-boot.run.profiles=local
```

Run a regular Java service:

```bash
cd backend
mvn -pl services/identity-service spring-boot:run
```

Services that depend on shared modules may need common modules installed first:

```bash
cd backend
mvn -pl common/common-events -am install
```

## ML Service

```bash
cd ml-service
py -3.12 -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe -m uvicorn app.main:app --reload --port 8090
```

Health endpoint:

```text
http://localhost:8090/health
```

Swagger UI:

```text
http://localhost:8090/docs
```

## Frontend

```bash
cd frontend
npm ci
npm run dev
```

Frontend URL:

```text
http://localhost:3000
```

## Local Infrastructure

Start the local infrastructure from Docker Compose:

```bash
docker compose --profile infra up -d
```

Default PostgreSQL connection:

```text
Host: localhost
Port: 5432
Database: voltcanary
User: voltcanary
Password: change_me
```

Default TimescaleDB connection:

```text
Host: localhost
Port: 5433
Database: voltcanary_telemetry
User: voltcanary
Password: change_me
```

Redpanda is exposed on `localhost:9092`, Redis on `localhost:6379`, MinIO on
`http://localhost:9000`, and MinIO Console on `http://localhost:9001`.

Start observability:

```bash
docker compose --profile infra --profile observability up -d
```

Prometheus is available at `http://localhost:9090`, Grafana at
`http://localhost:3001` with `admin` / `admin` by default.
Loki is available at `http://localhost:3100` and is provisioned as a Grafana
datasource for local container logs.

The frontend container installs the exact lockfile dependencies with `npm ci`
on startup before launching Vite. This refreshes persisted node_modules volumes
after dependency changes; an installation failure stops frontend startup.
Local container source watching uses polling so Windows-mounted edits invalidate
Vite's module cache. Compose settings are `FRONTEND_USE_POLLING` (default true)
and `FRONTEND_WATCH_INTERVAL_MS` (default 1000 ms); local Kubernetes uses the same
one-second interval.

View logs in Grafana:

1. Open `http://localhost:3001`.
2. Go to Explore.
3. Select the `Loki` datasource.
4. Query all local Compose logs:

```logql
{compose_project="voltcanary"}
```

Query one service:

```logql
{compose_service="api-gateway"}
```

Start application containers together with infrastructure:

```bash
docker compose --profile app up
```

Environment variables are documented in `.env.example`.

## Local Kubernetes

The current local Kubernetes deployment is documented in
[local Kubernetes guide](docs/current/operations/k8s-local.md). It uses Docker Desktop Kubernetes, Kustomize, local
`hostPath` source mounts, and production-like controls for stateless services.

Start the stack:

```powershell
pwsh -NoProfile -File scripts/render-local-k8s.ps1 | kubectl apply -f -
kubectl get deploy,hpa,pdb,pods -n voltcanary
```

Expose the frontend and API Gateway locally:

```powershell
kubectl -n voltcanary port-forward svc/frontend 3000:3000
kubectl -n voltcanary port-forward svc/api-gateway 8080:8080
```

The stateless services run with two replicas, HPA from two to four pods, and
PodDisruptionBudgets. Stateful services remain single-replica locally and need
clustered configuration or managed services for real production HA.

Kubernetes Dashboard:

```text
https://localhost:8443
```

Grafana:

```text
http://localhost:3001
```

## Documentation

Start with the [documentation index](docs/README.md).

- [Current architecture](docs/current/architecture/README.md), including service ownership and event flows.
- [HTTP contracts](docs/current/api/README.md) and [event contracts](docs/current/events/README.md).
- [Operations](docs/current/operations/README.md) and [verification runbooks](docs/current/flows/README.md).
- [Target architecture](docs/target/README.md) for work that is not fully implemented.
- [Architecture decisions](docs/adr/README.md) for context and tradeoffs.
- [Simulation](docs/current/simulation/README.md) and [integrations](docs/current/integrations/README.md).

## Reviewing the Code

A useful reading path is the [service ownership map](docs/current/architecture/02-service-boundaries.md),
then telemetry ingestion, durable event publication, and their failure-case tests:

- [Ingestion pipeline](backend/services/ingestion-service/src/main/java/com/voltcanary/ingestion/pipeline/DefaultTelemetryIngestionPipeline.java).
- [Telemetry outbox publisher](backend/services/telemetry-service/src/main/java/com/voltcanary/telemetry/producer/TelemetryOutboxPublisher.java)
  and [late-result tests](backend/services/telemetry-service/src/test/java/com/voltcanary/telemetry/OutboxLeaseBoundaryTest.java).
- [Browser session recovery tests](frontend/src/api/sessionRecovery.test.ts) for concurrent refresh and account changes.

The separate services make ownership and failure boundaries explicit, at the cost
of a larger local stack and cross-service consistency work. This is a
pre-production project; passing local tests does not establish production
capacity or availability. CI checks are defined in [the workflow](.github/workflows/ci.yml).

Backend tests without Docker use the local profile:

```bash
cd backend
mvn -Plocal-tests test
```

## Roadmap Source

Roadmap-level product or architecture changes are tracked in [OpenSpec](openspec/).
The [target architecture](docs/target/architecture.md) describes the direction;
[active specifications](openspec/specs/) define the contracts.
