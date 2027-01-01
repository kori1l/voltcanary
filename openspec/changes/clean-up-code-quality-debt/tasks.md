# Tasks

Identifiers such as D1 and N4 refer to [findings.md](findings.md). Full lists of places are in [inventory.md](inventory.md). Mark a task only after its check has passed.

## 1. Preparation

- [ ] 1.1 Run the full backend, frontend and ML test suites on the starting commit and record the results. Use Python 3.12 for ML.
- [ ] 1.2 Find out which active changes edit the same files and agree on the time for the mechanical commits.
- [ ] 1.3 Answer the open questions in design.md.
- [x] 1.4 Format the 240 files in a separate commit. `npm run format:check` passes.
- [x] 1.5 Remove the unused imports, rename the `useAccount` property in `OrganizationSetup.tsx`, and fix the ML lint and format errors. Frontend lint and both `ruff` commands pass.

## 2. Defects

Write a test that fails before each fix.

- [x] 2.1 D1, D15: move a failed final deletion to the back of the queue and remove the condition that never applies. Test: three failing deletions do not block a fourth.
- [x] 2.2 D2: remove the default internal token from code and reject it at startup outside local development. Set it explicitly in local compose files. Test both a missing and a published value.
- [x] 2.3 D3: base the artifact gate on the real load result and pass it when the requirement is off. Test all four combinations.
- [x] 2.4 D4: add timeouts to `OrganizationAuditReader` and return 403 only for a real refusal. Test a refusal, a timeout and a server error.
- [x] 2.5 D5: replace the lock map with the unique index and handling of a duplicate insert. Test two parallel events with one key.
- [x] 2.6 D6: remove the energy total when a run ends. Test the map after a finished run.
- [x] 2.7 D7: delete `SourceUsageRecorder` with its use in the pipeline.
- [x] 2.8 D8, D16: limit and expire the in-memory counters; set the Redis counter and its expiry in one step.
- [x] 2.9 D9: use the route identifier as the metric tag. Test that two device paths give one series.
- [x] 2.10 D10: report an unknown value when a metric query fails, in alert and analytics. Check that alerts and dashboards accept it.
- [x] 2.11 D11: start the reconciliation transaction through another component or a `TransactionTemplate`. Test rollback of a batch.
- [x] 2.12 D12, D13: move shared settings out of the local profile, set `open-in-view: false` in every JPA service, and give Kubernetes its own profile. Test startup without the local profile.
- [ ] 2.13 D14: leave a gap of one label horizon between training and test periods, in Java and Python. Test rows on the border. Compare model metrics before and after.
- [x] 2.14 D17: tag every container test and keep tests away from the default localhost addresses.

## 3. Queries and remote calls in loops

Each task includes a test that counts queries or calls for 1 and for many items.

- [x] 3.1 Telemetry: N1, N2, N3.
- [x] 3.2 Device: N4, N5, N6, N7, N8, N23.
- [x] 3.3 Analytics: N9, N10, N11, N12. Add batch endpoints in telemetry and device where they are missing.
- [x] 3.4 Alert: N13, N14, N15. Add a page limit to the escalation query.
- [x] 3.5 Dashboard, identity and simulator: N16, N17, N18.
- [x] 3.6 AI agent: N19, N20, N21, N22.
- [x] 3.7 Batch the row-by-row writes listed in section 2 of the findings.
- [x] 3.8 Replace the three reads that load too much with an existence query, aggregation in SQL and a metric filter in SQL.
- [x] 3.9 Read the remaining candidates in the inventory. Record each as a problem or as correct.

## 4. Transactions

- [x] 4.1 T1: fetch the page of processing bundles before taking the row lock. Test a slow device service and two parallel workers.
- [x] 4.2 T2: load rules and variable metadata before the transaction starts.
- [x] 4.3 T3: reserve usage without an open transaction, and release it when the start fails.
- [x] 4.4 Check the remaining calls between methods of one object in which an annotation has no effect.

## 5. Layers

- [x] 5.1 Define the typed error codes and one handler per service. Record the current status and body of each affected endpoint as tests.
- [x] 5.2 Replace HTTP exceptions below the controller: analytics, 140 places.
- [x] 5.3 The same for alert, 82 places.
- [x] 5.4 The same for ai-agent, 63 places.
- [x] 5.5 The same for device, 52 places, and telemetry, 18.
- [x] 5.6 The same for simulator, 13 places, identity, 3, and ingestion, 1.
- [x] 5.7 Move SQL out of the 26 service classes into repositories.
- [x] 5.8 Move `EntityManager` out of the 9 service classes, and Kafka access out of `IdentityOutboxPublisher`.
- [x] 5.9 Put a service or a port between the 13 controllers and their adapters.
- [x] 5.10 Remove DTO and service imports from the eight repositories.
- [x] 5.11 Move logic out of the long controller methods, and keep one shared `parseUserId`.
- [ ] 5.12 Remove the package cycles, starting with `adapter`, `orchestration` and `service` in ai-agent. Divide the crowded packages by use case.

## 6. Dependency injection

- [x] 6.1 Replace the `@Value` field in `OrganizationSelectionFilter` with typed settings in the constructor.
- [x] 6.2 Inject the clients and stores that are created by hand: `ToolExecutor`, `AlertAccessService`, `ReviewedRuleCutovers`, `JdbcCompilationBundleStore`, `JwtAccessTokenService`, `VariableEvaluator`.
- [x] 6.3 Remove `IntentOrchestration.meter` and pass the dependency to the constructor.
- [x] 6.4 Use shared JSON mappers. Keep a separate strict mapper only where the format needs it, with a name that says so.
- [ ] 6.5 Reduce constructors with more than 8 dependencies by separating responsibilities. Do not hide the dependencies in a holder object.
- [x] 6.6 Replace the overloads of the `Panel` record and the methods with more than 8 parameters by named value types.

## 7. Overloaded classes

- [x] 7.1 AI agent: split `DashboardCreationCompiler.compile`, `DashboardPlanningContext.enrich`, `PrimaryRuntime.engine`, `CreationTaskPlanning.prepare`, `PrimaryModelTransport.serialize`, `PrimarySkillPackages.build`.
- [x] 7.2 Analytics: split `WorkerIntervalFinalization`, `WorkerSessionFinalization`, `AnalyticsPrediction.prepare`, `MlTrainingWorker.execute` and the `AnalyticsOperationalMetrics` constructor.
- [x] 7.3 Dashboard: split `WidgetQueryPreparation.prepare`, `DashboardCompositionPreparation.prepare`, `WidgetCapabilities.forType`, `DashboardEvidenceExecution.query`.
- [x] 7.4 Ingestion, telemetry and simulator: split `DefaultTelemetryIngestionPipeline.ingest`, `TelemetryEventProcessor`, `SimulationRunManager`.
- [x] 7.5 Divide the largest stores and coordinators: `JdbcRuleDeployments`, `JdbcIntentPlanStore`, `RuleCompilationSnapshot`, `IntentOrchestration`, `WorkerRuleCompilationSnapshots`.
- [ ] 7.6 Review the remaining methods over 80 lines. Split those with several responsibilities and record why the others stay.

## 8. Types, time and errors

- [ ] 8.1 Replace raw status text with the owning enum, starting with `RuleDeploymentPolicy` and device deletion. Keep text only at an external boundary.
- [x] 8.2 Inject `Clock` where time affects a decision or a stored value.
- [x] 8.3 Replace `Thread.sleep` in tests with a controlled clock or a condition with a time limit.
- [x] 8.4 Review the 133 broad catch blocks: narrow the type and record a safe reason. Fix `DashboardEvidenceExecution:233` and `NativeImportReferences:99` first.
- [x] 8.5 Pass `Locale.ROOT` to the 14 case conversions.
- [x] 8.6 Move user-facing error text to message resources in English and Russian.
- [x] 8.7 Split `ai-agent-language.properties` into prompts and input patterns. Keep the Russian input it recognises, and run the assistant language tests.
- [x] 8.8 Replace nested ternary expressions.

## 9. Repeated and unused code

- [x] 9.1 Move identical technical classes to `backend/common`: `ProcessedEventService`, `SchedulerLockService`, `VclWorkerIdentityProperties`, `DeviceHistoryDeletionController`.
- [x] 9.2 Decide for each other copied class whether it is a shared contract or an independent model, and record the decision.
- [x] 9.3 Delete the unused classes listed in section 5 of the findings. For those used only by tests, delete the class with its test, or connect it if the behavior is needed.
- [ ] 9.4 Remove H2 workarounds from production code and run the affected tests on PostgreSQL.

## 10. Mechanical Java rewrite

- [x] 10.1 Replace inline full class names with imports, in a separate commit made by a tool.
- [x] 10.2 Add braces to every `if`, in a separate commit made by a tool.
- [x] 10.3 Add both commits and the formatting commit to `.git-blame-ignore-revs`.

## 11. Database

- [ ] 11.1 Check the 47 foreign keys on a database with realistic data. Record the query plan and the decision for each.
- [ ] 11.2 Add the needed indexes with new migrations. Create them concurrently on telemetry tables.
- [ ] 11.3 Set the connection pool size and JDBC batch size for each service from its load.

## 12. Frontend

- [x] 12.1 Fix the 245 effect dependency problems and turn the rule on.
- [x] 12.2 Show an error and a retry action where a failed load is ignored now.
- [ ] 12.3 Split `mlModuleApi.ts`, `MlSettingsPage.tsx`, `WidgetConfiguration.tsx`, `MlTrainingTab.tsx` and `DashboardEditor.tsx`. Review the other files over 400 lines.
- [ ] 12.4 Replace index keys in lists that can change, raw status text and unsafe `!` assertions.
- [ ] 12.5 Decide where the access token is stored and record the decision with its risks. Implementation may become a separate change.
- [ ] 12.6 Apply the decision on prototype screens from task 1.3.

## 13. ML service

- [x] 13.1 Narrow the broad `except` blocks. Do not catch `BaseException`.
- [x] 13.2 Simplify `_absolute_signal` and the functions with too many arguments.
- [x] 13.3 Fail with a clear message on a Python version other than 3.12 and update the setup guide.

## 14. Repository and deployment

- [ ] 14.1 Ask the owner, then remove `tr.txt`, the generated files in `artifacts/` and the unneeded `.gitkeep` files.
- [ ] 14.2 Build images for the backend services and use them in compose and Kubernetes instead of `mvn spring-boot:run` and `hostPath`.
- [x] 14.3 Add alert rules for the metrics that show an outage.
- [x] 14.4 Add a short rule for commit messages to the repository instructions.

## 15. Checks that keep the code clean

Turn each check on when its category is clean, or start with a baseline that can only shrink.

- [x] 15.1 Include `backend/common` and fully qualified annotations in `check-project-structure.ps1`. Fix the five constructors that it then reports.
- [x] 15.2 Add layer rules to `java-boundaries.mjs`: no SQL, `EntityManager`, Kafka or HTTP status in services, no adapter in controllers, no DTO or service in repositories, no new package cycles.
- [x] 15.3 Reject `new ObjectMapper()`, clients and stores created outside configuration.
- [x] 15.4 Turn the class size and constructor warnings into errors with a baseline. Add a method length rule.
- [x] 15.5 Reject case conversion without a locale, `now()` without a clock and empty catch blocks without a reason.
- [x] 15.6 Add a reusable test helper that counts queries and remote calls.
- [x] 15.7 Test every new rule with one accepted and one rejected example.

## 16. Final check

- [x] 16.1 Run the full backend, frontend and ML suites and compare them with task 1.1.
- [ ] 16.2 Run the main user flows through the Gateway: device creation, telemetry, dashboard, rule, alert, assistant and device deletion.
- [ ] 16.3 Compare response time and query count of the changed reads before and after.
- [x] 16.4 Repeat the scan and record the new counts next to the old ones.
- [x] 16.5 Update the architecture documentation. Run `npm run format:check`, `npm run docs:check`, `npm run structure:check`, `npm run architecture:check`, `npm run openspec:validate` and `git diff --check`.

## Evidence

Recorded on 2026-12-31 and 2027-01-01 for branch `work/code-quality`, which starts from `ca9bc825`. The container tests use their own databases and brokers under the Docker lease. The whole platform also ran once from this branch on its own volumes, while the shared stack was paused.

### Test runs

| Suite | Result |
| --- | --- |
| ai-agent, analytics, alert, dashboard | 753, 844, 162 and 233 tests, no failures |
| device, telemetry, ingestion, identity, simulator, gateway | 278, 182, 184, 77, 51 and 30 tests, no failures |
| Shared modules | 298 tests in 4 modules, no failures |
| Frontend | 899 tests in 200 files, lint, types, translations and build pass |
| ML | 113 tests, 4 skipped, no failures, on Python 3.12 in a container |
| Container tests, analytics and device | 83 and 163 tests |
| Container tests, telemetry, alert, ai-agent | 70, 55 and 30 tests |
| Container tests, dashboard, identity, ingestion | 13, 3 and 1 tests |
| Alert rules | Prometheus 2.55.1 loads all 8 rules without an error |
| Platform run, existing scenarios | identity (68 checks), dashboards, workspaces, alert and assistant trace pass |
| Platform run, monitoring | 15 of 15 targets are up, no alert fires |
| Platform run, median time | devices 13 ms, telemetry 15 ms, alerts 17 ms, dashboards 21 ms, panels 28 ms |

The platform run found a defect of this change. `InternalTelemetryFilter` accepted only GET, so telemetry answered 401 to the new batch reads and every analytics recalculation failed. The filter now accepts POST for the two batch reads. The alert scenario passed after telemetry was rebuilt with this fix in the same run. A failed recalculation now records its failure code.

Two of the 418 container tests failed at first: `CommercialPostgresTest` and `NativeImportsPostgresTest` in device expected the wrong type. The code was right; both classes pass with the corrected expectation. Gateway and simulator have no container tests. No other test expectation was changed to fit the new code, except the recorded order of generated prompts and schemas, which was random before.

### Counts before and now

The same script read both commits. Lines count after formatting, and the added braces make classes and methods longer.

| Category | Before | Now |
| --- | --- | --- |
| HTTP exceptions or types below the controller, files | 92 | 1 |
| SQL or `EntityManager` below the controller outside repositories, files | 44 | 2 |
| Controllers that import adapters | 13 | 0 |
| Repositories that depend upward, files | 8 | 0 |
| Clients, stores and mappers created by hand | 47 | 12 |
| Direct reads of the current time | 406 | 14 |
| Methods over 80 lines | 273 | 88 |
| Classes over 500 lines | 52 | 38 |
| Constructors and records with more than 8 parts | 69 | 47 |
| Package cycles | 47 | 8 |
| Broad catch blocks, including those with a reason | 272 | 172 |
| Text compared with upper-case literals | 237 | 86 |
| Inline class names | 3111 | 5 |
| `if` without braces | 4041 | 0 |
| Files that fail the format check | 240 | 0 |

The two files left under SQL import only `SQLException` to recognise a duplicate row. Places that remain are listed in `scripts/java-quality-baseline.json`.

### Why tasks are open

- **1.1:** the suites of the starting commit ran without containers, and ML on Python 3.10.
- **1.2:** sibling branches are still open: `ai-verification-wiring`, `ai-plan-recovery`, `ai-regression`, `ai-onboarding`, `console-redesign` and `release-readiness`. They will conflict with the mechanical commits and the moved assistant classes.
- **1.3, 12.5, 12.6, 14.1:** these need a decision of the owner.
- **2.13:** the gap is in place and tested; model metrics on real data were not compared.
- **5.12:** 8 cycles are left in ai-agent. They go through `AuthorizedPlanningContext`, used in about 90 files, and the skill contracts. Move them after the sibling branches are merged. The crowded packages were not divided.
- **6.5:** `PrimaryAssistant` has 12 dependencies and `PrimaryTurnRequests` 9. The other places are data records.
- **7.6:** 88 methods are left. Some are a single switch or transaction; others have too little local coverage for a safe split.
- **8.1:** `VclException` codes and the status in the VCL descriptions are still text, because typing them changes shared contracts. Many of the other comparisons are SQL type names.
- **9.4:** the affected tests pass on PostgreSQL, but `OwnerDatabaseClock` and `MlRegistryFence` still have a branch for H2.
- **11.1–11.3:** these need a database with realistic data and load.
- **14.2:** the services still start with `mvn spring-boot:run`.
- **16.2:** the run through the Gateway on 2027-01-01 passed for device creation, telemetry, dashboard, rule, alert, assistant with a fixture model and deletion that keeps the history. Deletion with the history stops at its last step, because `cfg_source_binding_snapshot` still references the device. `main` fixes this in `79789679`; this branch does not contain that commit yet.
- **16.3:** times after the change are in the table below; the starting commit was not measured.
- **12.3:** the five named files are split; six other files are still over 400 lines.
- **12.4:** 23 list items still use the index as `key`.

### Changes in behavior

- The simulator `start` stops only runs with an expired lease, and a tick no longer holds the device lock while it sends.
- Error texts of device and identity follow the language of the request; without one the answer is English.
- Internal check failures in device give a general text instead of their internal reason.
- The audit log writes enum names, for example `TARIFF` instead of `tariff`.
- The order of feature columns is fixed, so an earlier `contractMetadataHash` may not match. Local ML snapshots and models may need a rebuild.
- Prompts and schemas have a fixed order, so their digests differ from earlier ones once.
