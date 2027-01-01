# Agent Instructions

## Project Snapshot

VoltCanary is a predictive IoT analytics platform for connected appliances and
small physical assets. The repository is a monorepo with:

- `backend/` - Java 21, Spring Boot 4, Spring AI 2, Spring Cloud Gateway, Maven modules.
- `ml-service/` - Python 3.12, FastAPI ML lifecycle and inference service.
- `frontend/` - React 19, TypeScript, Vite web console.
- `deploy/` - Docker Compose, Kubernetes, Helm, observability manifests.
- `docs/` - architecture, API contracts, event contracts, ADRs, flows.
- `openspec/` - source of truth for non-trivial changes.

Use `rg` / `rg --files` first for repository search. On Windows PowerShell, if
`npm.ps1` is blocked by execution policy, check `Get-ExecutionPolicy -List` and
set `CurrentUser` to `RemoteSigned`.

The platform is pre-production. Prefer one current contract; obsolete API/data
formats do not require backward-compatibility paths. Local data may be migrated,
rebuilt or reset when needed within the task scope. Preserve supported features
and the correctness of current operations.

For an implementation request, complete the agreed change's features first,
then run its systematic tests and qualification together. Do not restart broad
verification campaigns after each small implementation slice.

## Parallel worktrees

Read [parallel local development](docs/current/operations/parallel-development.md).
Stay in the assigned checkout. Coordinate shared Docker writes and integration
through `python scripts/docker_lease.py run -- ...` or guarded entrypoints.
Hold one lease through setup, test and cleanup. Do not pause another stack,
merge branches, reset data or start paid runs without explicit scope.
Use independent local tests while busy. Design uses `npm.cmd run dev:design`
in frontend on port 3002 without the Docker lease.

## Mandatory Domain Values and Constants

These rules apply to every newly authored or changed source file, helper, adapter,
test and operational script. New files have no exemption.

- Closed sets of states, statuses, roles, modes, kinds, actions and outcomes MUST
  use the owning enum or existing typed enum contract. Search for it first; if
  missing, define the appropriate domain type before implementing consumers.
  Use Java `enum`, Python `Enum`/`StrEnum`, and TypeScript `enum` or the project's
  existing validated const-object contract with a derived closed type.
- A named string constant is NOT a substitute for an enum. Do not declare domain
  state as `String`/`str`/`string`, compare enum names to literals, or bypass the
  type with casts. Keep the type through decisions and method/DTO boundaries;
  serialize or parse only at external boundaries.
- Extract meaningful text tokens and numeric policy values into purpose-named
  constants or typed configuration, including single-use thresholds, limits,
  retry counts and durations. Names include meaning and units; avoid generic
  constants bags and names such as `NUMBER_100`.
- Human-facing text belongs in the owning localization resources. Open-ended
  device/metric names and external identifiers remain strings; do not turn them
  into a fixed platform enum. Ordinary arithmetic identities and independent
  wire-format test fixtures may remain literal.
- Before completion, inspect both the diff and new/untracked source files for
  raw domain strings and unexplained constants with `rg`. Fix violations in the
  current change; do not defer them to a follow-up or rely on compilation alone.

## Project Skills

Project-local skills live under `.codex/skills/`. Load only the skills relevant
to the task:

- `$voltcanary-openspec` - OpenSpec selection, apply, validation, and archiving.
- `$voltcanary-backend` - Java services, Maven modules, REST, Kafka, Flyway.
- `$voltcanary-ml-service` - FastAPI ML, datasets, features, model artifacts.
- `$voltcanary-frontend` - React/Vite console, API clients, UI workflow tests.
- `$voltcanary-local-ops` - Compose, local Kubernetes, ports, observability.
- `$voltcanary-docs-guidelines` - docs, ADRs, API/event contracts, guidelines.
- `$voltcanary-load-testing` - capacity profiles, load/soak/storage/scaling/recovery runs.
- `$voltcanary-load-test-analysis` - performance evidence, bottlenecks, claim-level verdicts.
- `$voltcanary-ai-chat-verification` - canonical live-model AI chat corpus, run evidence, and outcome grading.

For cross-service or product-facing work, start with `$voltcanary-openspec`,
then load the surface-specific skills needed for implementation.

## OpenSpec Workflow

VoltCanary uses OpenSpec for non-trivial product, architecture, dependency, API,
data, security, deployment, ML, analytics, alerting, recommendation, frontend
workflow, and cross-service changes.

When a user references an OpenSpec change, spec, or task, or when the requested
work is non-trivial, use `$voltcanary-openspec` before editing implementation
files. Keep change selection, task tracking, validation, and archiving details
inside that skill, not in this file.

Small local fixes that do not affect those surfaces may bypass OpenSpec.

## Commit Messages

The subject says what the change does and where, in the imperative and in at most
72 characters, for example "Release rate counters of finished runs". Do not use
subjects such as "add improvements". The body gives the reason and names the OpenSpec
change when there is one. Keep mechanical rewrites in their own commits and list them
in `.git-blame-ignore-revs`.

## Validation Baselines

Use the narrowest meaningful validation first, then broaden when the blast
radius justifies it:

- Repository/OpenSpec: `npm run openspec:validate`
- Repository structure: `npm run structure:check`
- Java layers and size rules: `npm run architecture:check`. The accepted old places are in
  `scripts/java-quality-baseline.json`; after removing some, run
  `npm run architecture:reduce-baseline`. Never add places to that file by hand.
- Backend all modules: `cd backend; mvn test`
- Backend one service: `cd backend; mvn -pl services/<service-name> -am test`
- ML service: `cd ml-service; .\.venv\Scripts\python.exe -m unittest discover -s app/tests`
- Frontend: `cd frontend; npm run typecheck; npm run test; npm run build`
- ML production smoke: `powershell -ExecutionPolicy Bypass -File scripts/ml-failure-prediction-docker-smoke.ps1 -StartStack -CiMode -TimeoutSeconds 600 -SummaryPath artifacts/ml-production-smoke-summary.json` for ML runtime/lifecycle/artifact/feature-contract/deployment changes.

Keep documentation in `docs/` aligned when OpenSpec-governed behavior changes.
Do not commit generated artifacts, logs, local environment files, or model
outputs unless the task explicitly requires them.
