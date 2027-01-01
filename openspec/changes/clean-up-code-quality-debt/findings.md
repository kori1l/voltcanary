# Findings

Review date: 2026-12-31, commit `ca9bc825`. Each item in sections 1–5 was read in the source unless it is marked as a candidate. Full lists of places are in [inventory.md](inventory.md).

Priority: **P1** can cause wrong behavior, an outage or a security problem. **P2** hurts performance or makes changes risky. **P3** is style and upkeep.

## Summary

| Area | Amount | Priority |
| --- | --- | --- |
| Defects | 16 | P1–P3 |
| Queries or remote calls in loops | 23 read and confirmed | P2 |
| Remote calls inside a transaction | 3 confirmed | P1–P2 |
| Service classes that use SQL or `EntityManager` directly | 34 classes | P2 |
| HTTP exceptions created below the controller | 372 in 87 files | P2 |
| Controllers that import an adapter class | 13 classes | P2 |
| Constructors with more than 8 dependencies | 18 by the structure script | P2 |
| Methods over 80 lines | 273 in 215 files | P2 |
| Classes over 500 lines | 52 | P2 |
| Raw status text | 327 candidates in 156 files | P2 |
| Broad catch that drops the exception | 133 candidates in 92 files | P2 |
| Foreign keys without an index | 47 candidates | P2 |
| Files that fail the format check | 240 | P3 |
| Inline full class names | 3111 in 655 files | P3 |
| `if` without braces | 4041 | P3 |

## 1. Defects

| ID | Priority | Place | Problem |
| --- | --- | --- | --- |
| D1 | P1 | device `DeviceDeletionCoordinator.resume` | The job takes the 3 oldest unfinished deletions. When the final step fails, only `last_error` is saved and `updated_at` stays the same, so the row remains the oldest. Three such rows stop all other deletions. |
| D2 | P1 | 30 places in backend production sources, also compose files and `deploy/connectors/hsl/provisioning.py` | `INTERNAL_SERVICE_TOKEN` falls back to the public value `dev-internal-token`. No startup check was found, so a deployment without the variable accepts a known token on internal endpoints. |
| D3 | P1 | `ml-service/app/services/approval_gates.py:116` | The gate result is the setting itself: `passed=profile.require_artifact_load_test`. Turning the requirement off fails the gate, and turning it on passes without looking at a load test result. |
| D4 | P1 | common-web `OrganizationAuditReader` | The HTTP client has no timeouts, so a hung device service holds request threads. Any failure, including an outage, is returned as 403. |
| D5 | P2 | alert `AlertDeduplicationService.locks` | A lock object is kept for every device, type, severity and hour, and never removed. Memory grows until restart. The lock also works in one process only; the unique index on `deduplication_key` is the real protection. |
| D6 | P2 | simulator `EnergyAccumulator.energyByRun` | Values of finished runs are never removed. `VehicleGpsGenerator` does remove its runs. |
| D7 | P2 | ingestion `SourceUsageRecorder` | The class only writes to a map. Its reader `lastSeen` has no callers, so it uses memory and does nothing. |
| D8 | P2 | ingestion `IngestionRateLimiter.counters` | When counting in memory, a counter is kept for every source, device, account and client address, and never removed. A caller that changes addresses can grow it. |
| D9 | P2 | gateway `DownstreamFailureGlobalFilter:46` | The raw request path, including identifiers, is a metric tag. Each new path creates a new time series. |
| D10 | P2 | alert `AlertOperationalMetrics:102,122`, analytics `AnalyticsOperationalMetrics:306,328,373` | A database failure is reported as `0`, which looks healthy. Telemetry returns `NaN` in the same case. |
| D11 | P2 | telemetry `TelemetryValidatedReconciliationService.reconcile:42` | A scheduled method calls a `@Transactional` method of the same object, so Spring does not start the transaction. Each outbox row is saved separately. |
| D12 | P2 | `deploy/k8s/base/config.yaml:12` | Kubernetes runs with the `local` profile. Seven services define their data source only in `application-local.yml`. |
| D13 | P2 | alert, analytics, telemetry | `open-in-view` is not set, so Spring keeps its default `true` and a database connection can be held for the whole request. The other JPA services switch it off, but only in the local profile. |
| D14 | P2 | `MlFeaturePartitions.java`, `failure_evaluation.py` | Training and test periods touch each other. A label looks ahead by its horizon, so training rows near the border can contain information from the test period. |
| D15 | P3 | device `DeviceDeletionCoordinator` | `steps.size() == participants.size() ? "COMPLETED" : "PENDING"` follows a `continue` for the same condition, so it always gives `PENDING`. |
| D16 | P3 | ingestion `IngestionRateLimiter.allowRedis` | The counter and its expiry are set by two Redis commands. A crash between them leaves a key forever. |
| D17 | P2 | 33 container test classes; service tests without their own database address | The classes had no `docker` tag, so the `local-tests` profile started containers. Other tests used the default localhost addresses and could reach a running development stack. Found during implementation. |

### Commands that fail now

| Command | Result |
| --- | --- |
| `npm run format:check` | 240 files: device 48, ingestion 47, ai-agent 45, alert 28, telemetry 16, common 14, dashboard 14, frontend 13, analytics 11, identity 4 |
| `npm run lint` in frontend | 3 errors: unused imports in `mlModuleApi.ts:12` and `nativeDataApi.ts:44`; `OrganizationSetup.tsx:79` is a false alarm, because a property is named `useAccount` |
| `ruff check app` in ml-service | 1 unused import, `test_validation_diagnostics.py:1` |
| `ruff format --check app` in ml-service | 2 files |

All of these commands run in CI. The CI history itself was not available during the review.

## 2. Queries and remote calls in loops

| ID | Place | What repeats |
| --- | --- | --- |
| N1 | telemetry `VehicleFleetController:56`, `PositionReads.fleetEvidence:50` | Latest position, and in the second case also history, for each of up to 100 devices |
| N2 | telemetry `TelemetryQueryService.getMetrics:243` | Unit lookup for each metric missing from the catalogue |
| N3 | telemetry `TelemetryValidatedReconciliationService` | Metrics and quality flags for each candidate reading |
| N4 | device `PositionSourceReads.fleet:74` | Existence check and source read for each of up to 100 targets |
| N5 | device `BusinessResourceAuthorization.subset:89` | Lookup for each identifier |
| N6 | device `ResourceGrantRepository.devices:184,194` | Query for each grant |
| N7 | device `JdbcSourceBindingCatalog.identities` | Query for each field key |
| N8 | device `VariableBundles.rebuild` | Variable revision for each binding |
| N9 | analytics `MlDatasetValidationService:82,107`, `MlDatasetMetricCoverage:61,141` | HTTP call for each device, then for each device and metric |
| N10 | analytics `MlDatasetTimeline:44`, `MlDatasetLabelReadinessService:87` | Maintenance windows for each device |
| N11 | analytics `AnalyticsInputReader:72,89` | HTTP call for each metric |
| N12 | analytics `VariableRuleEvaluation.evaluate` | `telemetry.active` downloads the same variable list of one device again for each rule |
| N13 | alert `AlertMaintenanceSuppressionService:91` | Existence check for each alert |
| N14 | alert `AlertEscalationWrites:75` | Lock, refresh and check for each alert. The candidate query has no limit |
| N15 | alert `HttpGrantScopeAuthority:48,91` | HTTP call for each target |
| N16 | dashboard `DefinitionBindings:60` | Scope request for each widget, without reuse. `WidgetScopeResolver.load` already reuses it |
| N17 | identity `IdentityLifecycleReconciliationJob:63` | HTTP call for each user, 100 per run |
| N18 | simulator `SimulationRunManager:304` | Usage check for each active run |
| N19 | ai-agent `ConversationStore.reconcile:353` | Count for each receipt |
| N20 | ai-agent `JdbcIntentPlanStore:792,806` | Count and maximum sequence for each fact |
| N21 | ai-agent `JdbcAssistantTraces` recovery | One or two status reads for each interrupted start |
| N22 | ai-agent `DashboardReviewHistory:69,82` | Two reads for each ancestor; depth is limited |
| N23 | device `Agreements:148` | Two reads for each account, two for each replaced revision; a rare administrator action |

Row-by-row writes that can be batched: `DashboardAudienceRepository:95`, `WorkspaceRepository.addTeam:187`, `PlanStore:123,134`, telemetry `ProcessingBundles:93`, `TelemetryEventProcessor` quality flags.

Reads that load too much: `DataSourceService.exists:411` loads every source of a device; `TelemetryQueryService.aggregateSeries` aggregates raw rows in Java; `latestMeasurements` filters metrics after loading.

**Checked and correct, do not change:** `TelemetryQueryService:119` and `AnalyticsReadService.risk` (one optional value, not a loop), `TelemetryFieldReads:41`, `AlertReadQueries:137`, `MaintenanceOperationService:260,313` (one query in the loop header), `NotificationAttemptService.claimNext`, `WidgetScopeResolver:237` (reused result), `TelemetryEvidenceService` (deliberate step-by-step index read with a limit).

There are only four JPA relations, all lazy, so the classic lazy collection problem does not occur.

## 3. Transactions

- **T1, P1:** telemetry `ProcessingReconciliation.reconcile` holds a row lock while it calls the device service over HTTP.
- **T2, P2:** analytics `VariableRuleEvaluation.evaluate` loads rules and variable metadata over HTTP inside `@Transactional`.
- **T3, P2:** simulator `SimulationRunManager.start` calls the usage service after writing the run and before commit.
- `AlertRuleService.test` was suspected and is correct: it runs with `NOT_SUPPORTED`.
- `JdbcDashboardTasks.recoverInterrupted` was suspected and is correct: it opens its own transaction.

## 4. Layers and dependency injection

- **SQL in services, 26 classes:** ai-agent `PlanStore`; alert `DeviceHistoryDeletion`, `MaintenanceWindowReconciliationService`, `ProcessedEventService`; analytics `AnalyticsJobWorker`, `AnalyticsRetentionCleanupService`, `DeviceHistoryDeletion`, `MaintenanceWindowReconciliationService`, `MlRegistryFence`, `ProcessedEventService`; device `AccountProvisioning`, `DeviceCreationTransaction`, `DeviceDeletionCoordinator`, `DeviceDeletionFinalization`, `DeviceDeletionService`, `LocationHierarchy`, `ProcessedEventService`, `SourceRuntimeReconciliation`; identity `IdentityLifecycleOutboxService`, `IdentityOutboxPublisher`, `RecoveryMailQueue`; simulator `DeviceHistoryDeletion`; telemetry `DeviceHistoryDeletion`, `ProcessedEventService`, `TelemetryValidatedReconciliationService`, `TrialRetention`.
- **`EntityManager` in services, 9 classes:** alert `NotificationAttemptService`, `AlertRuleWrites`; analytics `AnalyticsJobState`, `AnalyticsResultStore`, `MlFeatureSnapshotWrites`, `MlTrainingLeases`; device `DeviceCreationTransaction`, `MaintenanceQueries`; identity `LoginSessions`.
- **HTTP in services:** 224 web imports and 372 created HTTP exceptions. By service: analytics 140, alert 82, ai-agent 63, device 52, telemetry 18, simulator 13, identity 3, ingestion 1.
- **Controllers that import adapters, 13 classes:** listed in the inventory. Five belong to telemetry and four to alert.
- **Repositories that depend upward:** six import DTOs; `JdbcLoginProtectionStore` and `DashboardTelemetryRepository` import from the service package.
- **Logic in controllers:** `DashboardCatalogController.get` 73 lines, `DashboardQueryController.progressive` 70, `DashboardPositionController.read` 69. `parseUserId` is copied into four analytics controllers and two services.
- **Package cycles:** 19 pairs in ai-agent, 11 in device, 4 in identity, 3 each in ingestion, simulator and telemetry. The largest are `orchestration` with `service` and `adapter` with `service` in ai-agent.
- **Crowded packages:** ai-agent `service` 94 files, analytics `service` 93, analytics `vcl/adapter` 72, device `configurable/adapter` 62.
- **Injection:** one `@Value` field in `OrganizationSelectionFilter:17`. The structure script misses it because it does not scan `backend/common`. The script also looks only for the short names `@Autowired` and `@Value`, so five places with a fully qualified `@Autowired` pass unnoticed, a field in `AiAgentOrchestrator` and constructors in `ToolExecutor`, `HttpDashboardOwnership`, `DashboardWidgetQueries`, `SourceResolver`.
- **Created by hand:** `ToolExecutor` builds its own clients and mappers; `AlertAccessService.workspaceAction` creates a client on every call; `JdbcCompilationBundleStore` is created in six classes; `JwtAccessTokenService` in at least five places; `IntentOrchestration.meter` changes a field after construction. `ObjectMapper` is created outside configuration in 36 files, so JSON settings differ.
- **Too many dependencies:** `DurableJournalWindow` 23, `ConsultationWorker` 15, `SimulationRunManager` 14, `BoundedSkillRequests` 14, `DefaultTelemetryIngestionPipeline` 13, `TelemetryEventProcessor` 13, `PrimaryDomainPreparation` 13, `RuleJournalWindowBatch` 13, `DeviceService` 11. The `Panel` record has 20 fields and repeats its constructor with shorter parameter lists.

## 5. Overloaded classes and repeated code

- **Longest methods:** `DashboardCreationCompiler.compile` 445 lines, `WorkerIntervalFinalization.finishIntervalWindow` 408, `DashboardPlanningContext.enrich` 397, `PrimaryRuntime.engine` 393, `CreationTaskPlanning.prepare` 377, `PrimaryModelTransport.serialize` 354, `WidgetQueryPreparation.prepare` 353, `PrimarySkillPackages.build` 320, `DashboardCompositionPreparation.prepare` 311.
- **Largest classes:** `JdbcRuleDeployments` 1100 lines, `JdbcIntentPlanStore` 1094, `RuleCompilationSnapshot` 1041, `IntentOrchestration` 1037, `WorkerRuleCompilationSnapshots` 973.
- **Copied between services:** `ProcessedEventService` in four services and `VclWorkerIdentityProperties` in three are identical; `SchedulerLockService` in three is 92% the same; `DeviceHistoryDeletionController` in four is identical; five `MaintenanceWindow*` classes repeat in alert and analytics; also `DashboardEvidenceReads`, `DashboardReadAuthorization`, `WorkspaceEvidenceController`, `OpenApiConfig`.
- **Never used:** `CurrentUser`, `JwtClaims`, `CorrelationIdFilter`, `MlCanonicalMetricRowDto`, `MlDatasetVersionDto`, `ResolvedTelemetryMessage`. Used only by tests: `CompilationBundlePreparation`, `ProviderProposalNormalizer`.
- **Workarounds for the H2 test database in production code:** `JdbcDeviceFence:37`, `AccountProvisioning:61`.

## 6. Types, time, errors and text

- Statuses are compared as text in 156 files, for example `RuleDeploymentPolicy`, which receives `state().name()`. Device deletion states and the `ACTIVE` filter in `AnalyticsReadService` are plain text as well.
- The current time is read directly 386 times in 179 files, while 55 files already use `Clock`. Tests then have to wait: 22 `Thread.sleep` calls, the longest 10 seconds.
- 133 broad catch blocks drop the cause. Many hide it on purpose, to keep private data out of logs, but then nothing says why the call failed. Two empty blocks have no comment: `DashboardEvidenceExecution:233`, which also swallows thread interruption, and `NativeImportReferences:99`.
- 14 calls convert case without a locale. With a Turkish system locale, `VclCompiler:182` and similar code would produce wrong identifiers.
- Error text for users is written in English in Java: about 400 messages. Only three services have message resources.
- 19 nested ternary expressions.

### Russian text in the backend

There is no Russian text in backend Java, SQL or YAML. It is found only in:

- translation files `*-messages_ru.properties`, which is correct;
- `ai-agent-language.properties`, which holds prompts and patterns that must recognise Russian input. Its content is needed, but prompts, patterns and examples share one 61-line file with very long lines;
- 13 test files, mostly Russian user input, and several operational scripts.

## 7. Database

47 foreign keys have no index that starts with the key column. Deleting a parent row, or joining by the key, then scans the table. The count comes from reading the migrations and was not checked on a running database. Most important: `telemetry_quality_flags.reading_id`, `ml_training_runs.dataset_version_id`, `cfg_import_job.dataset_id`, `simulation_runs.config_id`, `ai_dashboard_turns.branch_id`, `maintenance_outcomes.operation_id`. Small tables may not need an index.

No Hikari pool size or Hibernate batch size is configured.

## 8. Frontend

- The rule for effect dependencies is off. Enabled, it reports 245 problems; most are in `VehicleConsole`, `MlSettingsPage`, `useHorizonLabelGeneration` and `useDeviceSimulationWorkspace`. Each can mean stale data on screen.
- 42 files exceed 400 lines, led by `mlModuleApi.ts` 846 and `MlSettingsPage.tsx` 667. 192 functions exceed the default complexity limit.
- 13 catch blocks ignore the error, so a failed load shows as an empty screen. Most are in dashboards.
- 42 list items use the index as `key`. 133 comparisons use raw status text. 39 places assert a value is present with `!`.
- The access token is stored in `localStorage`, where any injected script can read it.
- 23 prototype screens, 14.4 thousand lines, lie in the `frontend` root. They serve `dev:design`, but lint, type and format checks skip them.

## 9. ML service

- Three broad `except` blocks in production code: `artifact_providers.py:250`, `artifact_store.py:140` and `training_fit.py:19`, which catches `BaseException`.
- `baseline_scoring.py:125` `_absolute_signal` has complexity 16 against a limit of 10. Two functions take too many arguments: `internal_boundary.py:162` and `model_artifact_publisher.py:43`.
- The local environment uses Python 3.10, while the project needs 3.12. Eighteen tests then fail to import.

## 10. Repository and deployment

- Tracked files that do not belong: `tr.txt`, 17 generated files in `artifacts/`, and `.gitkeep` in ten directories that already have content.
- The compose file starts services with `mvn spring-boot:run`. No image definition for the backend services was found.
- Kubernetes manifests use 10 `hostPath` mounts. The Grafana alerting folder is empty.
- 51 commits are named "add improvements", so history does not explain changes.

## Not checked

- The full backend test suite was not run. Saved reports from 29–30 December show 3056 tests with 2 errors in `SimulationPersistenceTest`; that class passed when run again.
- No query plans, load runs or running containers were examined.
- Amounts marked as candidates come from an automated scan and include some acceptable code.
