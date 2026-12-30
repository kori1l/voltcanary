---
name: voltcanary-local-ops
description: VoltCanary local operations workflow for Docker Compose, local Kubernetes, Helm values, ports, environment variables, health checks, observability, smoke scripts, and diagnosing local deployment/runtime failures. Use when Codex runs, changes, or reviews deploy/, docker-compose.yml, scripts/, or local infrastructure docs.
---

# VoltCanary Local Ops

For concurrent work, wrap the Compose examples below with the Docker lease. Always check checkout ownership. Never switch another active stack implicitly. See [parallel development](../../../docs/current/operations/parallel-development.md).

## Before Editing

Use `$voltcanary-openspec` first for deployment, security, environment,
runtime, persistence, scaling, or cross-service topology changes.

Read these sources before changing local operations behavior:

- `README.md`
- `.env.example`
- `docker-compose.yml`
- `docs/current/operations/k8s-local.md`
- `docs/current/architecture/06-kubernetes-deployment.md`
- `docs/current/architecture/07-observability.md`
- `deploy/k8s/`, `deploy/helm/`, `scripts/`

## Compose

Use profiles intentionally:

```powershell
docker compose --profile infra up -d
docker compose --profile infra --profile observability up -d
docker compose --profile app up
```

Default local ports:

The frontend runs `npm ci` before starting Vite in Compose and the local
Kubernetes manifest. A persisted `.vite` directory does not prove that the
node_modules volume matches package-lock.json. Preserve the `&&` startup fence
so installation failures do not launch a stale dependency tree.
Local container source watches use Chokidar polling for Windows bind mounts;
Compose exposes FRONTEND_USE_POLLING and FRONTEND_WATCH_INTERVAL_MS (1000 ms).
Keep local Kubernetes aligned and verify that the served module changes after
a host edit, rather than treating a browser reload as cache invalidation.

- Frontend: `3000`
- API Gateway: `8080`
- Java services: `8081` through `8086`
- Simulator: `8087`; AI Agent: `8088`; private dashboard domain: `8089`
- ML service: `8090`
- cAdvisor: `8091`
- PostgreSQL: `5432`
- TimescaleDB: `5433`
- Redpanda: `9092`
- Redis: `6379`
- MinIO: `9000`, console `9001`
- Prometheus: `9090`
- Grafana: `3001`
- Loki: `3100`

## Kubernetes

For Docker Desktop Kubernetes:

```powershell
pwsh -NoProfile -File scripts/render-local-k8s.ps1 | kubectl apply -f -
kubectl get deploy,hpa,pdb,pods -n voltcanary
kubectl -n voltcanary port-forward svc/frontend 3000:3000
kubectl -n voltcanary port-forward svc/api-gateway 8080:8080
```

Keep local manifests aligned with `docs/current/operations/k8s-local.md` and Helm values when a
behavior is shared.

## Script Values

The [mandatory domain values and constants rules](../../../AGENTS.md#mandatory-domain-values-and-constants)
also apply to every NEW script and helper. Identify closed internal states before
implementation and reuse or define their enum/typed contract; named string
constants are not a replacement. Extract meaningful text tokens and numeric
policy into purpose-named constants or typed settings, even for a single use.
Parse external CLI/HTTP text at its boundary, then use typed internal decisions.
Before completion inspect the diff AND new/untracked scripts with `rg`; fix raw
state literals and unexplained constants now, without a cleanup TODO.

When writing or changing operational scripts, replace repeated or unexplained
ports, timeout durations, polling delays, retry counts and batch limits in the
changed flow with purpose-named variables (including units) or typed settings.
Use enums/typed closed sets for owned lifecycle decisions; keep external command
output parsing at the boundary. Do not propagate legacy magic literals into new
code or share a constant just because two unrelated values happen to be equal.
See `docs/current/architecture/localization-and-domain-values.md`.

## Diagnostics

For repository quality-script changes, run `npm run quality-tools:test` and the
affected guardrail (`npm run structure:check` or `npm run architecture:check`).

Check health endpoints before deeper debugging:

- Gateway: `http://localhost:8080/actuator/health`
- ML service: `http://localhost:8090/health`
- Frontend dev server: `http://localhost:3000`

Use Grafana Explore with the Loki datasource for Compose logs. Query all local
Compose logs with `{compose_project="voltcanary"}` or a single service with
`{compose_service="<service-name>"}`.

## Configurable Owner Docker Smoke

With gateway, identity, device, telemetry, analytics and alert services running,
run `python scripts/configurable-owner-docker-smoke.py` from the repository root.
It creates separate synthetic resources, verifies two exact typed native rows,
reviewed grant/policy APIs, static owner compilation and actual grant revocation.
Credentials stay in memory/stdin; the ignored summary contains fixture IDs.
No model call, executable bundle or RULE activation is dispatched.

## AI Graph Docker Smoke

With the application profile healthy and the existing local assistant generation
gate enabled, run `python scripts/ai-langgraph-workflow-docker-smoke.py
--restart-service --output artifacts/<new-run-directory>/summary.json` from the
repository root. It uses a separate synthetic account and local deterministic
provider on host port8128, two AI-service restarts and real owner APIs. It checks
clarification, exact create/update readback, same-ID editing, partial failure,
receipt replay and cleanup. Docker must reach host.docker.internal:8128.
Do not point real accounts at the fixture or treat its pass as model quality.
Preserve failed outputs; choose a fresh output directory for each run. See the
[runbook](../../../docs/current/flows/ai-creation-verification.md#langgraph-ordinary-api-docker-lifecycle--2026-11-12).

The optional `chain`/`source` scenarios also require the HSL overlay service and
one free connector binding slot. The smoke releases its own HSL devices through
the ordinary deletion receipt with history retained, including between chained
and standalone provisioning; decommission alone retains connector capacity.
Never clear existing bindings or raise the limit to make the smoke pass.

Use `--scenario dashboard-discovery` for creation without UI selection and
`--scenario latest-read` for owner evidence/history/read-only replay. Both request
the exact device through workflow.context; see the same Docker lifecycle runbook.

## ML Docker Smoke

Use `scripts/ml-failure-prediction-docker-smoke.ps1` as the primary local
Docker verification for the ML failure-prediction pipeline:

```powershell
powershell -ExecutionPolicy Bypass -File scripts/ml-failure-prediction-docker-smoke.ps1 -StartStack
```

When the stack is already running, omit `-StartStack`. Add
`-VerifyLifecycleCleanup` when the request asks to verify create/delete/archive
or lifecycle-impact behavior; that mode checks blocked destructive actions,
manual label delete, policy disable/delete, and archive paths for referenced ML
lineage records. Use `-CiMode -TimeoutSeconds 600 -SummaryPath artifacts/ml-production-smoke-summary.json`
for the CI-safe gate or release evidence run.

Never add secrets to tracked files. Put local values in `.env` and document
new required keys in `.env.example`.
