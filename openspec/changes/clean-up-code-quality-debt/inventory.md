# Inventory of locations

Generated on 2026-12-31 by a syntax tree scan of the production Java sources, at commit `ca9bc825`. Test sources are not included. Paths are relative to `src/main/java/com/voltcanary/` of the named module.

This file lists places. It does not say that every place is wrong: [findings.md](findings.md) holds the problems that were read and confirmed. Line numbers move as code changes, so search by name first.

## Counts for the mechanical categories

Too many places to list. The automated rewrite finds them again.

| Module | `if` without braces | Inline full class names | `now()` without a clock | Methods of 51–80 lines |
| --- | --- | --- | --- | --- |
| ai-agent-service | 1615 | 809 | 66 | 95 |
| alert-service | 178 | 158 | 61 | 20 |
| analytics-service | 775 | 648 | 77 | 83 |
| api-gateway | 8 | 0 | 1 | 0 |
| common-business-contracts | 46 | 1 | 0 | 0 |
| common-events | 27 | 28 | 0 | 1 |
| common-security | 11 | 12 | 1 | 2 |
| common-test | 1 | 0 | 6 | 0 |
| common-vcl | 184 | 132 | 0 | 12 |
| common-web | 55 | 39 | 9 | 1 |
| dashboard-service | 241 | 300 | 21 | 22 |
| device-service | 588 | 589 | 71 | 62 |
| identity-service | 12 | 48 | 22 | 0 |
| ingestion-service | 85 | 88 | 9 | 2 |
| simulator-service | 10 | 26 | 15 | 5 |
| telemetry-service | 205 | 233 | 27 | 22 |
| **Total** | **4041** | **3111** | **386** | **327** |

## Classes over 500 lines

Lines per file. Total: 52.

### ai-agent-service (23)

- `aiagent/adapter/JdbcIntentPlanStore.java`: 1094
- `aiagent/adapter/PrimaryModelTransport.java`: 760
- `aiagent/adapter/PrimaryPlannerProjection.java`: 741
- `aiagent/conversation/ConversationStore.java`: 574
- `aiagent/nativeops/NativeOwnerClient.java`: 611
- `aiagent/orchestration/collaboration/ConsultationPolicy.java`: 689
- `aiagent/orchestration/collaboration/ConsultationWorker.java`: 552
- `aiagent/orchestration/context/BoundedSkillRequests.java`: 690
- `aiagent/orchestration/contract/AssistantProtocol.java`: 678
- `aiagent/orchestration/contract/SkillRegistry.java`: 540
- `aiagent/orchestration/plan/IntentOrchestration.java`: 1037
- `aiagent/service/AiAgentOrchestrator.java`: 521
- `aiagent/service/AuthorizedPlanningContext.java`: 622
- `aiagent/service/DashboardCreationCompiler.java`: 733
- `aiagent/service/DashboardOperationCompiler.java`: 754
- `aiagent/service/DashboardPlanningContext.java`: 612
- `aiagent/service/DashboardTaskConversation.java`: 649
- `aiagent/service/PlanStore.java`: 532
- `aiagent/service/PrimaryAssistant.java`: 670
- `aiagent/service/PrimaryDomainPreparation.java`: 686
- `aiagent/service/PrimaryRuntime.java`: 525
- `aiagent/service/PrimarySkillPackages.java`: 558
- `aiagent/service/ToolExecutor.java`: 525

### alert-service (1)

- `alert/configurable/adapter/RuleWindowAlertEffects.java`: 874

### analytics-service (12)

- `analytics/service/MlTrainingWorker.java`: 605
- `analytics/vcl/KeyedStateStore.java`: 553
- `analytics/vcl/VclSessionAbsenceKernel.java`: 807
- `analytics/vcl/adapter/DurableJournalWindow.java`: 576
- `analytics/vcl/adapter/JdbcKeyedStateStore.java`: 600
- `analytics/vcl/adapter/JdbcRuleDeployments.java`: 1100
- `analytics/vcl/adapter/RuleCompilationSnapshot.java`: 1041
- `analytics/vcl/adapter/RuleCompilationSnapshots.java`: 670
- `analytics/vcl/adapter/RuleIntervalPreparation.java`: 926
- `analytics/vcl/adapter/RuleJournalWindowBatch.java`: 784
- `analytics/vcl/adapter/RuleSessionPreparation.java`: 547
- `analytics/vcl/adapter/WorkerRuleCompilationSnapshots.java`: 973

### common-vcl (1)

- `vcl/VclGraphCompiler.java`: 591

### dashboard-service (5)

- `dashboard/adapter/JdbcDashboardStorage.java`: 502
- `dashboard/domain/WidgetCapabilities.java`: 581
- `dashboard/query/DashboardEvidenceExecution.java`: 545
- `dashboard/query/WidgetEvidenceProjection.java`: 577
- `dashboard/templates/DashboardCompositionPreparation.java`: 657

### device-service (7)

- `device/configurable/adapter/JdbcNativeDatasetCatalog.java`: 533
- `device/configurable/adapter/JdbcNativeHistoryRows.java`: 615
- `device/configurable/adapter/JdbcNativeImports.java`: 782
- `device/configurable/adapter/JdbcNativeRowQueries.java`: 566
- `device/configurable/adapter/JdbcNativeSharing.java`: 661
- `device/configurable/adapter/NativeSchemaMigrationReviews.java`: 575
- `device/service/DataSourceService.java`: 671

### simulator-service (1)

- `simulator/runner/SimulationRunManager.java`: 569

### telemetry-service (2)

- `telemetry/observation/SourceCoverageAttestations.java`: 628
- `telemetry/service/EnergyPeriodReadService.java`: 635

## Classes of 351–500 lines

Lines per file. Total: 81.

### ai-agent-service (24)

- `aiagent/adapter/JdbcAssistantTraces.java`: 398
- `aiagent/adapter/JdbcAttemptLedger.java`: 433
- `aiagent/adapter/JdbcCollaborationStore.java`: 445
- `aiagent/adapter/PrivateKnowledgeSearchLoader.java`: 499
- `aiagent/adapter/ScopedDomainContextLoaders.java`: 460
- `aiagent/devicegroup/DeviceGroupWorkflow.java`: 369
- `aiagent/domain/DashboardTaskState.java`: 364
- `aiagent/llm/LlmPlanSanitizer.java`: 409
- `aiagent/nativeops/NativeTableWorkflow.java`: 406
- `aiagent/orchestration/collaboration/RequirementChanges.java`: 470
- `aiagent/orchestration/plan/IntentPlanActions.java`: 486
- `aiagent/orchestration/plan/IntentPlanGraph.java`: 409
- `aiagent/orchestration/plan/IntentPlans.java`: 406
- `aiagent/orchestration/plan/RoutedIntentModels.java`: 430
- `aiagent/orchestration/routing/BudgetedModelCalls.java`: 396
- `aiagent/orchestration/routing/RoutedModelCalls.java`: 439
- `aiagent/service/CreationTaskPlanning.java`: 499
- `aiagent/service/DashboardCapabilityContext.java`: 361
- `aiagent/service/DashboardIntentEdits.java`: 365
- `aiagent/service/DashboardOperationSchema.java`: 485
- `aiagent/service/DeviceCreationCompiler.java`: 369
- `aiagent/service/PlanClarifications.java`: 412
- `aiagent/service/PrimaryCommandPreparation.java`: 483
- `aiagent/service/RuleBasedPlanning.java`: 474

### alert-service (3)

- `alert/notification/application/NotificationAttemptService.java`: 420
- `alert/notification/application/NotificationDeliveryWorker.java`: 458
- `alert/service/AlertRuleService.java`: 412

### analytics-service (28)

- `analytics/controller/MlDatasetController.java`: 350
- `analytics/ml/MlInferenceRequest.java`: 422
- `analytics/observability/AnalyticsOperationalMetrics.java`: 377
- `analytics/service/MlDatasetCandidateWindows.java`: 417
- `analytics/service/MlDatasetMaterializationService.java`: 413
- `analytics/service/MlDatasetSupportService.java`: 372
- `analytics/service/MlDeploymentPolicyService.java`: 428
- `analytics/service/MlExternalDatasetImportService.java`: 356
- `analytics/service/MlExternalImportParser.java`: 381
- `analytics/service/MlHorizonLabelGenerationService.java`: 379
- `analytics/service/MlTrainingService.java`: 438
- `analytics/vcl/DurableDurationWitness.java`: 404
- `analytics/vcl/DurableZoneSession.java`: 366
- `analytics/vcl/VclDurationWitnessKernel.java`: 489
- `analytics/vcl/VclScalarEvaluator.java`: 375
- `analytics/vcl/VclWindowAggregateKernel.java`: 413
- `analytics/vcl/VclWindowSessionKernel.java`: 424
- `analytics/vcl/VclZoneSessionKernel.java`: 427
- `analytics/vcl/adapter/IntervalWindowSchedule.java`: 428
- `analytics/vcl/adapter/JdbcKeyedCorrections.java`: 431
- `analytics/vcl/adapter/JdbcPausedRuleState.java`: 425
- `analytics/vcl/adapter/NativeAsOfOwner.java`: 353
- `analytics/vcl/adapter/ReviewedRuleCompilation.java`: 458
- `analytics/vcl/adapter/ReviewedWindowCorrections.java`: 494
- `analytics/vcl/adapter/SourceCaptureSnapshot.java`: 371
- `analytics/vcl/adapter/WorkerIntervalFinalization.java`: 486
- `analytics/vcl/adapter/WorkerSessionFinalization.java`: 448
- `analytics/vcl/adapter/WorkerSourceCaptureReads.java`: 417

### common-vcl (2)

- `vcl/VclCompiler.java`: 430
- `vcl/VclObservationPage.java`: 449

### dashboard-service (8)

- `dashboard/adapter/DashboardBusinessReads.java`: 386
- `dashboard/adapter/HttpDashboardEvidenceReads.java`: 499
- `dashboard/application/DashboardCapabilityResolution.java`: 479
- `dashboard/application/DefinitionValidation.java`: 366
- `dashboard/contract/QueryTypes.java`: 350
- `dashboard/query/WidgetQueryPreparation.java`: 419
- `dashboard/sharing/DashboardSharing.java`: 404
- `dashboard/templates/DashboardTaskTemplates.java`: 382

### device-service (11)

- `device/configurable/adapter/JdbcCollectionReviews.java`: 453
- `device/configurable/adapter/JdbcSourceBindingCatalog.java`: 420
- `device/configurable/adapter/NativeImportChunks.java`: 459
- `device/configurable/adapter/NativeImportReferences.java`: 355
- `device/configurable/adapter/NativeRowDml.java`: 351
- `device/configurable/adapter/NativeSchemaMigrationStages.java`: 492
- `device/configurable/adapter/NativeStageRows.java`: 413
- `device/configurable/domain/NativeImportInput.java`: 364
- `device/service/DeviceService.java`: 498
- `device/service/MaintenanceOperationService.java`: 437
- `device/service/MaintenanceWindowService.java`: 474

### ingestion-service (1)

- `ingestion/connector/ConnectorSupervisor.java`: 366

### telemetry-service (4)

- `telemetry/domain/EnergyPeriodCalculator.java`: 361
- `telemetry/repository/DashboardTelemetryRepository.java`: 357
- `telemetry/repository/TelemetryMeasurementRepository.java`: 469
- `telemetry/service/TelemetryEventProcessor.java`: 429

## Methods over 80 lines

Line, method name, length. Total: 273.

### ai-agent-service (90)

- `aiagent/adapter/BudgetedEmbedding.java`: 140 `exchange` (135)
- `aiagent/adapter/JdbcAssistantTraces.java`: 84 `append` (150)
- `aiagent/adapter/JdbcAttemptLedger.java`: 225 `finish` (88)
- `aiagent/adapter/JdbcCollaborationStore.java`: 112 `updateInTransaction` (102)
- `aiagent/adapter/JdbcDashboardTasks.java`: 100 `accept` (82)
- `aiagent/adapter/JdbcIntentPlanStore.java`: 160 `beginInTransaction` (199), 625 `commitRequirementsInTransaction` (88), 730 `commitInTransaction` (140)
- `aiagent/adapter/PrimaryModelTransport.java`: 214 `serialize` (354)
- `aiagent/adapter/PrimaryPlannerProjection.java`: 68 `PrimaryPlannerProjection` (163), 236 `request` (125), 491 `normalize` (117)
- `aiagent/adapter/PrimaryPromptProjection.java`: 39 `changeContext` (98)
- `aiagent/adapter/PrivateKnowledgeSearchLoader.java`: 32 `definition` (310), 179 `initial` (94), 343 `resolveDefinition` (156)
- `aiagent/adapter/ScopedDomainContextLoaders.java`: 160 `fetch` (94)
- `aiagent/adapter/WidgetCatalogueProjection.java`: 47 `compact` (83)
- `aiagent/adapter/springai/SpringAiModels.java`: 46 `open` (139)
- `aiagent/config/PrimaryAssistantConfiguration.java`: 178 `primaryRuntime` (112)
- `aiagent/conversation/AssistantConversations.java`: 81 `submit` (144)
- `aiagent/conversation/ConversationContinuation.java`: 24 `resolve` (110)
- `aiagent/llm/LlmPlanSanitizer.java`: 180 `sanitize` (108)
- `aiagent/nativeops/NativeCollectionDraft.java`: 148 `schema` (82)
- `aiagent/nativeops/NativeMappingSkill.java`: 26 `create` (85)
- `aiagent/nativeops/NativeTableSkill.java`: 28 `create` (119)
- `aiagent/nativeops/NativeTableWorkflow.java`: 102 `prepareMapping` (81), 223 `prepare` (161)
- `aiagent/orchestration/collaboration/ConsultationPolicy.java`: 37 `request` (143), 181 `claim` (84)
- `aiagent/orchestration/collaboration/ConsultationWorker.java`: 248 `authorize` (119)
- `aiagent/orchestration/collaboration/NameConsultation.java`: 27 `run` (201)
- `aiagent/orchestration/collaboration/QuestionArbiter.java`: 32 `decide` (128)
- `aiagent/orchestration/context/BoundedSkillRequests.java`: 195 `step` (159), 493 `dialogue` (110)
- `aiagent/orchestration/plan/IntentOrchestration.java`: 212 `decide` (139), 421 `run` (199)
- `aiagent/orchestration/plan/IntentPlanActions.java`: 136 `confirmationGraph` (120), 271 `control` (84)
- `aiagent/orchestration/plan/IntentPlanGraph.java`: 37 `apply` (152), 207 `validate` (95)
- `aiagent/orchestration/plan/IntentPreparationFailures.java`: 22 `resolve` (101)
- `aiagent/orchestration/plan/IntentReviewLifecycle.java`: 99 `collect` (144)
- `aiagent/orchestration/plan/IntentStepTransitions.java`: 19 `accept` (111)
- `aiagent/orchestration/plan/RequirementPlanEdits.java`: 36 `apply` (82)
- `aiagent/orchestration/plan/RoutedIntentModels.java`: 311 `invoke` (119)
- `aiagent/orchestration/routing/BudgetedModelCalls.java`: 84 `call` (218)
- `aiagent/orchestration/routing/ModelRouting.java`: 153 `select` (113)
- `aiagent/orchestration/routing/RoutedModelCalls.java`: 171 `call` (147), 338 `consult` (101)
- `aiagent/service/ActionPlanner.java`: 37 `plan` (217)
- `aiagent/service/AiAgentOrchestrator.java`: 217 `execute` (204)
- `aiagent/service/AuthorizedPlanningContext.java`: 143 `prepare` (109), 253 `revalidate` (124)
- `aiagent/service/CreationTaskPlanning.java`: 62 `prepare` (377)
- `aiagent/service/DashboardCapabilityContext.java`: 35 `enrich` (223)
- `aiagent/service/DashboardCompositionCompiler.java`: 64 `compile` (202)
- `aiagent/service/DashboardCreationCompiler.java`: 82 `compile` (445)
- `aiagent/service/DashboardDataReferences.java`: 16 `resolve` (106)
- `aiagent/service/DashboardIntentEdits.java`: 44 `apply` (161), 206 `describe` (98)
- `aiagent/service/DashboardOperationCompiler.java`: 145 `apply` (130), 276 `show` (150)
- `aiagent/service/DashboardOperationSchema.java`: 64 `envelope` (270)
- `aiagent/service/DashboardPlanningContext.java`: 161 `enrich` (397)
- `aiagent/service/DashboardSkillContract.java`: 60 `project` (85)
- `aiagent/service/DashboardSkillGuide.java`: 27 `render` (119)
- `aiagent/service/DashboardTaskConversation.java`: 151 `clarify` (100), 311 `perform` (179)
- `aiagent/service/DashboardVehicleFields.java`: 14 `normalize` (85)
- `aiagent/service/DeviceCreationCompiler.java`: 52 `compile` (180)
- `aiagent/service/DeviceOutputNormalization.java`: 14 `normalize` (90)
- `aiagent/service/LatestTelemetryRead.java`: 24 `read` (85)
- `aiagent/service/PlanClarifications.java`: 78 `prepare` (190)
- `aiagent/service/PrimaryAssistant.java`: 254 `submit` (161), 428 `detail` (99)
- `aiagent/service/PrimaryCommandPreparation.java`: 88 `prepare` (240)
- `aiagent/service/PrimaryDashboardReviews.java`: 30 `prepare` (107)
- `aiagent/service/PrimaryDashboardVerification.java`: 18 `verify` (126)
- `aiagent/service/PrimaryDomainPreparation.java`: 107 `plannerChoices` (81), 299 `build` (178), 490 `validateProposal` (109)
- `aiagent/service/PrimaryRuntime.java`: 132 `engine` (393)
- `aiagent/service/PrimarySkillPackages.java`: 47 `build` (320), 436 `fields` (122)
- `aiagent/service/RuleBasedPlanning.java`: 32 `plan` (217)
- `aiagent/service/ToolExecutor.java`: 100 `execute` (94)
- `aiagent/service/WidgetCatalogueSearch.java`: 71 `search` (102)
- `aiagent/vehicle/VehicleMonitoringSkill.java`: 73 `create` (118)
- `aiagent/vehicle/VehiclePrimaryDomain.java`: 207 `prepare` (132)

### alert-service (13)

- `alert/configurable/adapter/HttpGrantScopeAuthority.java`: 35 `validate` (96)
- `alert/configurable/adapter/JdbcGrantReviews.java`: 31 `reserve` (84)
- `alert/configurable/adapter/NativeDatasetDependencies.java`: 29 `inspect` (148)
- `alert/configurable/adapter/RuleCutoverReviews.java`: 39 `prepare` (86)
- `alert/configurable/adapter/RuleWindowAlertEffects.java`: 55 `apply` (202), 546 `settle` (91)
- `alert/configurable/adapter/WindowAlertProposal.java`: 41 `parse` (145)
- `alert/configurable/adapter/WorkerGrantScopeAuthority.java`: 47 `validate` (124), 194 `verifyWindowSource` (90)
- `alert/observability/AlertOperationalMetrics.java`: 16 `AlertOperationalMetrics` (81)
- `alert/repository/DashboardIncidentRepository.java`: 30 `read` (99)
- `alert/service/AlertRuleDefinition.java`: 85 `applyUpdate` (81)
- `alert/service/VariableRuleValidation.java`: 58 `validate` (90)

### analytics-service (81)

- `analytics/ml/MlClient.java`: 63 `requestTraining` (98), 171 `requestPrediction` (134)
- `analytics/observability/AnalyticsOperationalMetrics.java`: 25 `AnalyticsOperationalMetrics` (276)
- `analytics/repository/DashboardAnalyticsRepository.java`: 29 `read` (96)
- `analytics/service/AnalyticsComputation.java`: 47 `calculate` (96)
- `analytics/service/AnalyticsPrediction.java`: 46 `prepare` (277)
- `analytics/service/AnalyticsPredictionTraceService.java`: 81 `predictionPayload` (92)
- `analytics/service/AnalyticsRecalculationService.java`: 50 `recalculate` (93)
- `analytics/service/MlDatasetCandidateWindows.java`: 49 `candidateWindows` (134), 184 `candidateDraft` (94)
- `analytics/service/MlDatasetLabelReadinessService.java`: 31 `labelReadiness` (135)
- `analytics/service/MlDatasetMaterializationService.java`: 60 `persist` (120)
- `analytics/service/MlDatasetMetricCoverage.java`: 104 `metricCoverage` (122)
- `analytics/service/MlDatasetPreviewService.java`: 37 `previewInternalTelemetryDataset` (103), 167 `previewHash` (98)
- `analytics/service/MlDatasetValidationService.java`: 61 `validateTelemetry` (208)
- `analytics/service/MlExternalDatasetImportService.java`: 82 `importFile` (82)
- `analytics/service/MlHorizonLabelMaterialization.java`: 43 `generateLabels` (105)
- `analytics/service/MlImportedDatasetFeatureBuilder.java`: 22 `generate` (150)
- `analytics/service/MlInternalTelemetryFeatureBuilder.java`: 22 `generate` (152)
- `analytics/service/MlPreviewDecisions.java`: 24 `previewDecision` (180)
- `analytics/service/MlTrainingWorker.java`: 79 `execute` (235)
- `analytics/telemetry/TelemetryClient.java`: 41 `readings` (89)
- `analytics/variable/VariableRuleEvaluation.java`: 98 `evaluateOne` (142)
- `analytics/vcl/CompilationOwnerValidation.java`: 146 `verify` (99)
- `analytics/vcl/DurableDurationWitness.java`: 56 `process` (93)
- `analytics/vcl/DurableSustained.java`: 111 `replayHistory` (101)
- `analytics/vcl/VclDurationWitnessKernel.java`: 348 `reduce` (110)
- `analytics/vcl/VclIntervalUnionKernel.java`: 72 `evaluate` (99)
- `analytics/vcl/VclScalarEvaluator.java`: 161 `call` (83)
- `analytics/vcl/VclSessionAbsenceKernel.java`: 173 `compile` (113), 491 `evaluate` (162)
- `analytics/vcl/VclWindowAggregateKernel.java`: 84 `Plan` (85), 241 `evaluate` (122)
- `analytics/vcl/VclWindowSessionKernel.java`: 122 `compile` (97), 225 `observe` (136)
- `analytics/vcl/VclZoneSessionKernel.java`: 148 `compile` (92)
- `analytics/vcl/adapter/DurableJournalWindow.java`: 249 `consumeDue` (205)
- `analytics/vcl/adapter/IntervalWindowSchedule.java`: 329 `stageRoute` (97)
- `analytics/vcl/adapter/JdbcKeyedCorrections.java`: 70 `appendWindowCorrection` (190)
- `analytics/vcl/adapter/JdbcKeyedDelivery.java`: 129 `deliverAlert` (92)
- `analytics/vcl/adapter/JdbcKeyedRekeyTransactions.java`: 58 `consumeRekey` (112)
- `analytics/vcl/adapter/JdbcKeyedTimers.java`: 210 `due` (83)
- `analytics/vcl/adapter/JdbcKeyedTransitions.java`: 103 `commit` (130)
- `analytics/vcl/adapter/JdbcPausedRuleState.java`: 138 `closePausedSustained` (90), 272 `closePausedWindow` (122)
- `analytics/vcl/adapter/JdbcRuleDeployments.java`: 456 `cutover` (107)
- `analytics/vcl/adapter/NativeDatasetDependencies.java`: 73 `scan` (86)
- `analytics/vcl/adapter/NativeDatasetSnapshots.java`: 78 `describe` (98)
- `analytics/vcl/adapter/ReviewedRuleCompilation.java`: 81 `previewSession` (105)
- `analytics/vcl/adapter/ReviewedWindowCorrections.java`: 134 `historicalAlertOutputs` (81), 232 `reconstructHistoricalWindow` (177), 410 `evaluateHistoricalWindow` (84)
- `analytics/vcl/adapter/RuleBundleValidation.java`: 31 `bundleValidation` (198)
- `analytics/vcl/adapter/RuleCompilationSnapshots.java`: 555 `capture` (115)
- `analytics/vcl/adapter/RuleIntervalPreparation.java`: 106 `stageIntervalWindows` (132), 318 `intervalEvaluatorPlanDigest` (82), 485 `finalizeJournalIntervalUnion` (81), 567 `previewJournalIntervalUnion` (113)
- `analytics/vcl/adapter/RuleJournalWindowBatch.java`: 446 `durable` (102), 679 `reduceWindow` (83)
- `analytics/vcl/adapter/RuleLookupPreparation.java`: 55 `prepare` (84)
- `analytics/vcl/adapter/RuleSessionPreparation.java`: 205 `sessionEvaluatorPlanDigest` (110), 393 `readSessionAbsenceInput` (131)
- `analytics/vcl/adapter/RuleSourceStartCheckpoints.java`: 35 `prepare` (93)
- `analytics/vcl/adapter/RuleSustainedPreparation.java`: 227 `previewSustained` (88)
- `analytics/vcl/adapter/SessionAbsenceSchedule.java`: 43 `schedule` (95)
- `analytics/vcl/adapter/WorkerCircleReads.java`: 73 `read` (90)
- `analytics/vcl/adapter/WorkerDatasetAsOfReads.java`: 125 `read` (109)
- `analytics/vcl/adapter/WorkerDueWindows.java`: 79 `drain` (102)
- `analytics/vcl/adapter/WorkerGrantReads.java`: 45 `read` (92)
- `analytics/vcl/adapter/WorkerIntervalFinalization.java`: 23 `finishIntervalWindow` (408)
- `analytics/vcl/adapter/WorkerPolicyReads.java`: 49 `read` (110)
- `analytics/vcl/adapter/WorkerRuleCompilationSnapshots.java`: 176 `openObservation` (226), 704 `reviewedInput` (101), 811 `restoreWindow` (144)
- `analytics/vcl/adapter/WorkerSessionFinalization.java`: 77 `finishSessionAbsence` (254)
- `analytics/vcl/adapter/WorkerStartCheckpoints.java`: 183 `restore` (142)
- `analytics/vcl/adapter/WorkerSustainedFinalization.java`: 25 `finishSustained` (112), 138 `finalizeSustained` (171)
- `analytics/vcl/adapter/WorkerWindowAlertDelivery.java`: 92 `send` (155)

### common-vcl (5)

- `vcl/VclExpressionTypes.java`: 62 `inferType` (127)
- `vcl/VclGraphCompiler.java`: 91 `resolve` (172), 387 `measure` (117)
- `vcl/VclObservationPage.java`: 233 `validateObservation` (96)
- `vcl/VclSourceCoverage.java`: 132 `parse` (118)

### common-web (1)

- `common/web/DashboardScopeAuthorization.java`: 67 `renewedScope` (89)

### dashboard-service (17)

- `dashboard/adapter/DashboardBusinessReads.java`: 141 `costPeriod` (130), 272 `operations` (104)
- `dashboard/application/DashboardCapabilityResolution.java`: 52 `resolve` (199)
- `dashboard/application/DefinitionValidation.java`: 47 `validate` (110)
- `dashboard/domain/WidgetCapabilities.java`: 204 `forType` (288)
- `dashboard/query/CompactDashboardEvidence.java`: 32 `compact` (143)
- `dashboard/query/DashboardEvidenceExecution.java`: 150 `query` (241)
- `dashboard/query/WidgetEvidenceProjection.java`: 55 `project` (98)
- `dashboard/query/WidgetQueryDecoder.java`: 126 `config` (173)
- `dashboard/query/WidgetQueryPreparation.java`: 66 `prepare` (353)
- `dashboard/query/WidgetScopeResolver.java`: 34 `resolve` (86), 134 `capabilities` (95)
- `dashboard/sharing/DashboardSharing.java`: 304 `viewerDefinition` (86)
- `dashboard/templates/DashboardCompositionPreparation.java`: 280 `prepare` (311)
- `dashboard/templates/DashboardTaskTemplates.java`: 42 `catalog` (205)
- `dashboard/templates/DashboardTemplateAssembler.java`: 36 `assemble` (123)
- `dashboard/templates/DashboardTemplatePreparation.java`: 59 `prepare` (195)

### device-service (43)

- `device/business/OperationalFacts.java`: 81 `save` (99), 181 `schedule` (100)
- `device/commercial/UsageLedger.java`: 92 `reserve` (114)
- `device/configurable/adapter/JdbcNativeDatasetCatalog.java`: 45 `register` (134)
- `device/configurable/adapter/JdbcNativeHistoryLeases.java`: 24 `acquire` (91)
- `device/configurable/adapter/JdbcNativeHistoryRows.java`: 295 `revision` (103), 399 `query` (107)
- `device/configurable/adapter/JdbcNativeImports.java`: 115 `validate` (135), 258 `apply` (115), 604 `view` (104)
- `device/configurable/adapter/JdbcNativeRowReviews.java`: 37 `reserve` (85), 123 `prepare` (92)
- `device/configurable/adapter/JdbcNativeSharedRows.java`: 34 `discover` (99)
- `device/configurable/adapter/JdbcNativeSharing.java`: 34 `prepare` (138), 180 `apply` (97)
- `device/configurable/adapter/NativeHistoryCatalog.java`: 17 `verify` (102)
- `device/configurable/adapter/NativeImportChunks.java`: 104 `advance` (189)
- `device/configurable/adapter/NativeImportPlans.java`: 77 `validate` (159)
- `device/configurable/adapter/NativeImportReferences.java`: 154 `load` (85)
- `device/configurable/adapter/NativeImportStages.java`: 60 `provision` (126), 187 `cutover` (97)
- `device/configurable/adapter/NativeMigrationImpact.java`: 30 `inspect` (158)
- `device/configurable/adapter/NativeMutationValidation.java`: 56 `compile` (108)
- `device/configurable/adapter/NativeReferenceGuards.java`: 49 `deleting` (82)
- `device/configurable/adapter/NativeRowDml.java`: 42 `mutate` (152)
- `device/configurable/adapter/NativeSchemaArchive.java`: 21 `apply` (131)
- `device/configurable/adapter/NativeSchemaMigrationPlans.java`: 38 `prepare` (136)
- `device/configurable/adapter/NativeSchemaMigrationReviews.java`: 50 `reserve` (109), 160 `prepare` (181)
- `device/configurable/adapter/NativeSchemaMigrationStages.java`: 46 `apply` (168), 223 `check` (94), 391 `cutover` (97)
- `device/configurable/adapter/NativeSnapshotAsOf.java`: 177 `split` (98)
- `device/configurable/adapter/NativeStageRows.java`: 189 `verifyTable` (85)
- `device/configurable/adapter/NativeWorkspaceGrantScope.java`: 23 `load` (152)
- `device/configurable/application/SourceMappingConfirmations.java`: 54 `confirm` (100)
- `device/configurable/domain/NativeImportInput.java`: 236 `conversion` (101)
- `device/configurable/domain/SourceBindingDefinition.java`: 61 `project` (88)
- `device/controller/DatasetErrors.java`: 39 `handle` (110)
- `device/repository/DashboardMaintenanceRepository.java`: 25 `read` (92)
- `device/repository/DashboardScopeRepository.java`: 51 `resolve` (144)
- `device/service/MaintenanceOperationService.java`: 135 `update` (104)
- `device/variable/application/VariableBindings.java`: 90 `apply` (98)

### ingestion-service (3)

- `ingestion/adapter/opcua/OpcUaAdapterConfig.java`: 51 `from` (101)
- `ingestion/ingress/IngressOrchestrator.java`: 55 `ingestHttpBatch` (88)
- `ingestion/pipeline/DefaultTelemetryIngestionPipeline.java`: 75 `ingest` (240)

### simulator-service (4)

- `simulator/runner/SimulationRunManager.java`: 109 `start` (112), 398 `tickWithinTransaction` (98)
- `simulator/yaml/SimulationTemplates.java`: 19 `template` (83)
- `simulator/yaml/VehicleGpsYamlValidation.java`: 19 `validate` (186)

### telemetry-service (16)

- `telemetry/domain/EnergyPeriodCalculator.java`: 215 `calculate` (117)
- `telemetry/observation/ObservationCapture.java`: 112 `capture` (156)
- `telemetry/observation/ObservationProjection.java`: 27 `validateSchema` (147), 175 `project` (94)
- `telemetry/observation/ObservationReads.java`: 40 `read` (182)
- `telemetry/repository/DashboardTelemetryRepository.java`: 33 `read` (108), 248 `series` (88)
- `telemetry/repository/TelemetryEnvelopeRepository.java`: 45 `read` (112)
- `telemetry/service/EnergyPeriodReadService.java`: 135 `readBatch` (117), 371 `period` (114), 486 `device` (127)
- `telemetry/service/TelemetryEventProcessor.java`: 56 `processInput` (143)
- `telemetry/variable/VariableDashboardSeries.java`: 24 `read` (120)
- `telemetry/variable/VariableSeriesQueries.java`: 104 `read` (98)
- `telemetry/variable/VariableTelemetry.java`: 64 `materialize` (99)
- `telemetry/variable/domain/VariableEvaluator.java`: 111 `visit` (103)

## Constructors with more than 8 dependencies

The structure script reports more, because it also counts records and package-private classes. Total: 15.

### alert-service (1)

- `alert/notification/application/NotificationDeliveryWorker.java`:37 `NotificationDeliveryWorker(10) lombok`

### analytics-service (3)

- `analytics/service/MlDatasetMaterializationService.java`:31 `MlDatasetMaterializationService(10) lombok`
- `analytics/service/MlExternalDatasetImportService.java`:39 `MlExternalDatasetImportService(9) lombok`
- `analytics/service/MlTrainingWorker.java`:48 `MlTrainingWorker(10) lombok`

### dashboard-service (5)

- `dashboard/templates/DashboardCompositionPreparation.java`:50 `Panel(19)`
- `dashboard/templates/DashboardCompositionPreparation.java`:95 `Panel(18)`
- `dashboard/templates/DashboardCompositionPreparation.java`:138 `Panel(17)`
- `dashboard/templates/DashboardCompositionPreparation.java`:179 `Panel(16)`
- `dashboard/templates/DashboardCompositionPreparation.java`:218 `Panel(13)`

### device-service (2)

- `device/service/DeviceService.java`:35 `DeviceService(11) lombok`
- `device/variable/application/VariableBindings.java`:22 `VariableBindings(9) lombok`

### ingestion-service (2)

- `ingestion/connector/ConnectorSupervisor.java`:30 `ConnectorSupervisor(9) lombok`
- `ingestion/pipeline/DefaultTelemetryIngestionPipeline.java`:45 `DefaultTelemetryIngestionPipeline(13)`

### simulator-service (1)

- `simulator/runner/SimulationRunManager.java`:66 `SimulationRunManager(14)`

### telemetry-service (1)

- `telemetry/service/TelemetryEventProcessor.java`:30 `TelemetryEventProcessor(13) lombok`

## Methods with more than 8 parameters

Line and method, with the number of parameters. Total: 79.

### ai-agent-service (28)

- `aiagent/adapter/BudgetedEmbedding.java`: 38 `searchPrivateKnowledge(15)`, 83 `searchPrivateKnowledge(13)`, 140 `exchange(12)`
- `aiagent/adapter/JdbcIntentPlanStore.java`: 133 `begin(9)`, 160 `beginInTransaction(9)`, 599 `commitRequirements(9)`, 625 `commitRequirementsInTransaction(9)`
- `aiagent/config/PrimaryAssistantConfiguration.java`: 48 `primaryAssistant(11)`, 98 `primaryDomain(10)`, 143 `primaryDomainExtensions(10)`, 178 `primaryRuntime(25)`
- `aiagent/orchestration/collaboration/ConsultationPolicy.java`: 181 `claim(10)`, 288 `complete(9)`
- `aiagent/orchestration/collaboration/NameConsultation.java`: 27 `run(9)`
- `aiagent/orchestration/collaboration/RequirementChanges.java`: 87 `answer(9)`, 139 `answer(10)`
- `aiagent/orchestration/plan/IntentPlanStore.java`: 37 `begin(9)`
- `aiagent/orchestration/plan/IntentPlans.java`: 202 `revise(10)`
- `aiagent/orchestration/routing/ModelRouting.java`: 129 `select(9)`, 153 `select(9)`
- `aiagent/orchestration/routing/RoutedModelCalls.java`: 84 `call(10)`, 111 `call(11)`, 140 `call(12)`, 171 `call(13)`, 338 `consult(13)`
- `aiagent/service/DashboardTaskConversation.java`: 311 `perform(9)`
- `aiagent/service/PrimaryCommandPreparation.java`: 88 `prepare(9)`
- `aiagent/service/PrimaryDashboardReviews.java`: 30 `prepare(10)`

### alert-service (6)

- `alert/configurable/adapter/RuleWindowAlertEffects.java`: 376 `appendCorrectionEvent(10)`
- `alert/controller/AlertController.java`: 51 `listAlerts(11)`, 73 `alertSummary(10)`, 94 `pageAlerts(12)`, 119 `supportSearchAlerts(12)`
- `alert/service/AlertCreationWrites.java`: 177 `createAlert(18)`

### analytics-service (29)

- `analytics/anomaly/AnomalyDetector.java`: 175 `anomaly(9)`
- `analytics/service/AnalyticsBaselineFeatureService.java`: 71 `featureSet(9)`
- `analytics/service/AnalyticsPredictionTraceService.java`: 35 `buildPredictionResult(10)`
- `analytics/service/AnalyticsResultStore.java`: 44 `save(10)`
- `analytics/service/MlDatasetCandidateWindows.java`: 49 `candidateWindows(12)`, 184 `candidateDraft(15)`
- `analytics/service/MlDemoModelSeeder.java`: 104 `demoModel(10)`
- `analytics/service/MlExternalDatasetImportService.java`: 209 `createImportedFile(9)`
- `analytics/vcl/adapter/IntervalWindowSchedule.java`: 329 `stageRoute(11)`
- `analytics/vcl/adapter/RuleCompilationSnapshot.java`: 508 `stageIntervalWindows(9)`, 628 `finalizeJournalIntervalUnion(9)`, 652 `previewJournalIntervalUnion(10)`
- `analytics/vcl/adapter/RuleCompilationSnapshots.java`: 119 `prepareStartCheckpoint(11)`, 149 `cutover(13)`
- `analytics/vcl/adapter/RuleIntervalPreparation.java`: 106 `stageIntervalWindows(9)`, 485 `finalizeJournalIntervalUnion(9)`, 567 `previewJournalIntervalUnion(10)`
- `analytics/vcl/adapter/RuleJournalWindowBatch.java`: 446 `durable(9)`
- `analytics/vcl/adapter/RuleZoneBatch.java`: 163 `durable(10)`
- `analytics/vcl/adapter/SessionAbsenceSchedule.java`: 43 `schedule(10)`
- `analytics/vcl/adapter/SessionAlertProposal.java`: 30 `create(10)`, 57 `create(11)`, 87 `createSession(12)`, 134 `createIntervalPrefix(11)`, 164 `create(13)`
- `analytics/vcl/adapter/WorkerDatasetAsOfReads.java`: 81 `lookup(9)`
- `analytics/vcl/adapter/WorkerRuleCompilationSnapshots.java`: 176 `openObservation(11)`, 565 `readSessionFacts(9)`
- `analytics/vcl/adapter/WorkerSessionFinalization.java`: 368 `readSessionFacts(9)`

### dashboard-service (5)

- `dashboard/application/DashboardCapabilityResolution.java`: 318 `choice(12)`, 386 `requireCompatible(9)`
- `dashboard/application/DashboardDrafts.java`: 93 `saveReviewed(9)`
- `dashboard/query/DashboardEvidenceExecution.java`: 150 `query(9)`
- `dashboard/query/DashboardWidgetQueries.java`: 158 `queryDefinition(9)`

### device-service (4)

- `device/configurable/adapter/NativeImportIntegrity.java`: 18 `digest(10)`
- `device/configurable/adapter/NativeSchemaArchive.java`: 21 `apply(10)`
- `device/controller/MaintenanceOperationController.java`: 33 `list(9)`
- `device/service/MaintenanceOperationService.java`: 45 `list(9)`

### telemetry-service (7)

- `telemetry/controller/TelemetryController.java`: 41 `freshness(9)`, 57 `readings(9)`, 86 `exportReadings(11)`, 130 `envelope(9)`
- `telemetry/controller/TelemetryEvidenceController.java`: 45 `interval(9)`
- `telemetry/controller/VariableTelemetryController.java`: 86 `readings(11)`
- `telemetry/variable/VariableSeriesQueries.java`: 104 `read(9)`

## Controllers and error handlers with long methods

Methods over 40 lines in controller packages. Total: 11.

### alert-service (1)

- `alert/controller/ConfigurableRuleErrors.java`:35 `handle 52`

### dashboard-service (4)

- `dashboard/controller/DashboardCatalogController.java`:121 `get 73`
- `dashboard/controller/DashboardDraftController.java`:53 `save 45`
- `dashboard/controller/DashboardPreferencesController.java`:40 `put 44`
- `dashboard/controller/DashboardQueryController.java`:65 `progressive 70`

### device-service (2)

- `device/controller/BusinessFactsController.java`:187 `operationRead 50`
- `device/controller/DatasetErrors.java`:39 `handle 110`

### telemetry-service (4)

- `telemetry/controller/DashboardPositionController.java`:26 `read 69`
- `telemetry/controller/SourceCoverageController.java`:37 `attest 51`
- `telemetry/controller/TelemetryController.java`:86 `exportReadings 43`
- `telemetry/controller/VariableTelemetryController.java`:86 `readings 44`

## Controllers that import an adapter class

One line per import. Total: 17.

### ai-agent-service (2)

- `aiagent/controller/AssistantRequirementsController.java`:4 `JdbcCollaborationStore`
- `aiagent/controller/AssistantRequirementsController.java`:5 `JdbcIntentPlanStore`

### alert-service (4)

- `alert/controller/NativeDatasetDependenciesController.java`:5 `NativeDatasetDependencies`
- `alert/controller/RuleCutoverReviewsController.java`:3 `RuleCutoverReviews`
- `alert/controller/RulePauseReviewsController.java`:3 `RulePauseReviews`
- `alert/controller/RuleWindowAlertEffectsController.java`:4 `RuleWindowAlertEffects`

### analytics-service (4)

- `analytics/controller/NativeDatasetDependenciesController.java`:5 `NativeDatasetDependencies`
- `analytics/controller/ReviewedRuleCutoversController.java`:7 `JdbcRuleDeployments`
- `analytics/controller/ReviewedRuleCutoversController.java`:8 `ReviewedRuleCutovers`
- `analytics/controller/ReviewedRuleCutoversController.java`:9 `RuleCompilationSnapshots`

### device-service (1)

- `device/controller/DataLanguageController.java`:4 `JdbcNativeRowQueries`

### telemetry-service (6)

- `telemetry/controller/DashboardEnergyController.java`:6 `DashboardReadAuthorization`
- `telemetry/controller/DashboardPositionController.java`:4 `DashboardReadAuthorization`
- `telemetry/controller/DashboardPositionController.java`:5 `PositionSourceAccess`
- `telemetry/controller/PositionController.java`:3 `PositionSourceAccess`
- `telemetry/controller/VariableTelemetryController.java`:4 `VariableSourceAccess`
- `telemetry/controller/VehicleFleetController.java`:4 `PositionSourceAccess`

## Services that import JDBC

One line per import. Total: 30.

### ai-agent-service (1)

- `aiagent/service/PlanStore.java`:25 `JdbcTemplate`

### alert-service (3)

- `alert/service/DeviceHistoryDeletion.java`:7 `JdbcTemplate`
- `alert/service/MaintenanceWindowReconciliationService.java`:15 `JdbcTemplate`
- `alert/service/ProcessedEventService.java`:7 `JdbcTemplate`

### analytics-service (7)

- `analytics/service/AnalyticsJobWorker.java`:12 `JdbcTemplate`
- `analytics/service/AnalyticsRetentionCleanupService.java`:9 `JdbcTemplate`
- `analytics/service/DeviceHistoryDeletion.java`:7 `JdbcTemplate`
- `analytics/service/MaintenanceWindowReconciliationService.java`:16 `JdbcTemplate`
- `analytics/service/MlRegistryFence.java`:5 `ConnectionCallback`
- `analytics/service/MlRegistryFence.java`:6 `JdbcTemplate`
- `analytics/service/ProcessedEventService.java`:7 `JdbcTemplate`

### device-service (9)

- `device/service/AccountProvisioning.java`:11 `ConnectionCallback`
- `device/service/AccountProvisioning.java`:12 `JdbcTemplate`
- `device/service/DeviceCreationTransaction.java`:18 `JdbcTemplate`
- `device/service/DeviceDeletionCoordinator.java`:10 `JdbcTemplate`
- `device/service/DeviceDeletionFinalization.java`:6 `JdbcTemplate`
- `device/service/DeviceDeletionService.java`:20 `JdbcTemplate`
- `device/service/LocationHierarchy.java`:7 `JdbcTemplate`
- `device/service/ProcessedEventService.java`:7 `JdbcTemplate`
- `device/service/SourceRuntimeReconciliation.java`:9 `JdbcTemplate`

### identity-service (3)

- `identity/service/IdentityLifecycleOutboxService.java`:15 `JdbcTemplate`
- `identity/service/IdentityOutboxPublisher.java`:9 `JdbcTemplate`
- `identity/service/RecoveryMailQueue.java`:7 `JdbcTemplate`

### simulator-service (1)

- `simulator/service/DeviceHistoryDeletion.java`:6 `JdbcTemplate`

### telemetry-service (6)

- `telemetry/service/DeviceHistoryDeletion.java`:6 `JdbcTemplate`
- `telemetry/service/ProcessedEventService.java`:7 `JdbcTemplate`
- `telemetry/service/TelemetryValidatedReconciliationService.java`:8 `ResultSet`
- `telemetry/service/TelemetryValidatedReconciliationService.java`:17 `JdbcTemplate`
- `telemetry/service/TelemetryValidatedReconciliationService.java`:18 `RowCallbackHandler`
- `telemetry/service/TrialRetention.java`:6 `JdbcTemplate`

## Services that import EntityManager

Total: 9.

### alert-service (2)

- `alert/notification/application/NotificationAttemptService.java`:20
- `alert/service/AlertRuleWrites.java`:5

### analytics-service (4)

- `analytics/service/AnalyticsJobState.java`:6
- `analytics/service/AnalyticsResultStore.java`:16
- `analytics/service/MlFeatureSnapshotWrites.java`:9
- `analytics/service/MlTrainingLeases.java`:6

### device-service (2)

- `device/service/DeviceCreationTransaction.java`:9
- `device/service/MaintenanceQueries.java`:6

### identity-service (1)

- `identity/service/LoginSessions.java`:10

## Repositories that import a DTO

Total: 14.

### device-service (7)

- `device/repository/DashboardScopeRepository.java`:12 `DashboardScopeRequest`
- `device/repository/DashboardScopeRepository.java`:13 `DashboardScopeResponse`
- `device/repository/DashboardScopeRepository.java`:14 `DeviceEntry`
- `device/repository/DashboardScopeRepository.java`:15 `LocationEntry`
- `device/repository/EnergyMeterRepository.java`:8 `EnergyMeterRequest`
- `device/repository/ProcessingBundleRepository.java`:9 `Entry`
- `device/repository/ProcessingBundleRepository.java`:10 `RuntimeTarget`

### telemetry-service (7)

- `telemetry/repository/PositionRepository.java`:8 `Point`
- `telemetry/repository/TelemetryEnvelopeRepository.java`:3 `TelemetryChartPointResponse`
- `telemetry/repository/TelemetryEnvelopeRepository.java`:4 `TelemetryEnvelopeResponse`
- `telemetry/repository/TelemetryEnvelopeRepository.java`:5 `Bucket`
- `telemetry/repository/TelemetryEnvelopeRepository.java`:6 `Summary`
- `telemetry/repository/TelemetryMeasurementRepository.java`:5 `ObservationFreshness`
- `telemetry/repository/TelemetryMeasurementRepository.java`:6 `SourceEvidence`

## Repositories that import a service

Total: 2.

### identity-service (1)

- `identity/repository/JdbcLoginProtectionStore.java`:5 `LoginProtectionStore`

### telemetry-service (1)

- `telemetry/repository/DashboardTelemetryRepository.java`:7 `MetricCatalog`

## HTTP exceptions created below the controller

Lines where a `ResponseStatusException` is created in service, domain, repository or orchestration packages. Total: 372.

### ai-agent-service (63)

- `aiagent/service/AiAgentOrchestrator.java`: 182, 242
- `aiagent/service/AiModelProviderService.java`: 65, 174, 201, 251
- `aiagent/service/AiModelSelectionService.java`: 81, 103, 118, 121, 140, 147
- `aiagent/service/AuthorizedPlanningContext.java`: 115, 131, 136, 193, 274, 288, 297, 361, 444, 449, 547, 559, 575, 579, 609
- `aiagent/service/CreationTaskPlanning.java`: 369
- `aiagent/service/DashboardCapabilityContext.java`: 57, 64, 68, 73, 83, 143, 264, 270, 309, 318, 353
- `aiagent/service/DashboardPlanningContext.java`: 610
- `aiagent/service/DashboardReviewHistory.java`: 216
- `aiagent/service/DashboardTaskContext.java`: 27, 63, 116
- `aiagent/service/DashboardTaskConversation.java`: 162, 188, 460, 521, 635, 643
- `aiagent/service/PlanClarifications.java`: 90, 97, 103, 112, 349
- `aiagent/service/PlanStore.java`: 97, 171, 211, 224, 226, 230, 469
- `aiagent/service/PlanningInputGuard.java`: 81

### alert-service (82)

- `alert/notification/application/NotificationAttemptService.java`: 346, 354, 386
- `alert/notification/application/NotificationChannelService.java`: 136, 146, 156, 167, 174, 213, 216, 227, 240, 262, 286
- `alert/notification/application/NotificationDeliveryOperationsService.java`: 172, 185
- `alert/notification/application/NotificationPreferenceService.java`: 134, 231
- `alert/service/AlertAccessService.java`: 66, 86, 98, 119, 127, 137, 154, 160, 166, 176, 201, 203, 213, 216, 222, 226, 228, 245, 256, 280
- `alert/service/AlertLifecycleWrites.java`: 134
- `alert/service/AlertReadQueries.java`: 75
- `alert/service/AlertRuleDefinition.java`: 33, 87, 171, 179, 186, 195, 207, 216, 228, 244, 250, 253, 267, 273, 283, 292
- `alert/service/AlertRuleEvaluationClient.java`: 92, 106
- `alert/service/AlertRuleService.java`: 86, 150, 161, 183, 231, 278, 285, 305, 312, 347, 355
- `alert/service/AlertRuleWrites.java`: 57, 79, 82
- `alert/service/AlertService.java`: 94
- `alert/service/DashboardEvidenceReads.java`: 40
- `alert/service/RuleDestinations.java`: 31, 37, 39
- `alert/service/VariableRuleValidation.java`: 84, 92, 107, 135, 142

### analytics-service (140)

- `analytics/service/AnalyticsAccessService.java`: 42, 56, 67, 85, 96, 113, 124, 135
- `analytics/service/DashboardEvidenceReads.java`: 40
- `analytics/service/DeviceHistoryDeletion.java`: 61
- `analytics/service/MlDatasetLifecycleService.java`: 85, 103, 122, 137, 140, 149, 177
- `analytics/service/MlDatasetMaterializationService.java`: 190
- `analytics/service/MlDatasetQueryService.java`: 54, 86, 89, 94
- `analytics/service/MlDatasetSupportService.java`: 325
- `analytics/service/MlDatasetValidationService.java`: 31, 42, 45, 51, 57
- `analytics/service/MlDeploymentAuditWriter.java`: 46
- `analytics/service/MlDeploymentPolicyService.java`: 54, 93, 180, 261, 311, 322, 325, 337, 341, 373, 382, 393, 399, 413
- `analytics/service/MlExternalDatasetImportService.java`: 114, 308, 314, 325, 337
- `analytics/service/MlExternalImportParser.java`: 142, 374
- `analytics/service/MlFeatureGenerationService.java`: 38
- `analytics/service/MlFeatureHashService.java`: 26
- `analytics/service/MlFeatureInputReader.java`: 41, 44, 75, 103
- `analytics/service/MlFeatureSnapshotLifecycleService.java`: 41, 92, 132, 135, 146
- `analytics/service/MlFeatureSnapshotWrites.java`: 41, 50
- `analytics/service/MlHorizonLabelGenerationService.java`: 84, 91, 101, 154, 260, 263
- `analytics/service/MlHorizonLabelMaterialization.java`: 52
- `analytics/service/MlImportCsv.java`: 34, 40
- `analytics/service/MlImportSchema.java`: 56, 86, 107
- `analytics/service/MlLabelService.java`: 34, 75, 78, 81, 104, 107, 136, 139, 168, 171, 187, 193, 203, 232
- `analytics/service/MlModelApprovalGateVerifier.java`: 28, 34, 40, 46, 60, 69, 76, 98, 117
- `analytics/service/MlModelLifecycleService.java`: 107, 146, 188, 226, 256, 260, 319
- `analytics/service/MlModelQueryService.java`: 52, 55
- `analytics/service/MlPolicyService.java`: 112
- `analytics/service/MlPolicyValidator.java`: 14, 20
- `analytics/service/MlTrainingService.java`: 58, 61, 64, 72, 75, 81, 112, 121, 127, 133, 166, 197, 200, 208, 232, 263, 269, 312, 330, 345, 348, 388, 417
- `analytics/service/RuleEvaluationService.java`: 37, 209, 215, 218, 221, 230, 236

### device-service (52)

- `device/repository/DashboardScopeRepository.java`: 122
- `device/service/DashboardMaintenanceReads.java`: 34, 79, 101
- `device/service/DashboardScopeReadService.java`: 46, 56, 65, 68
- `device/service/DataSourceService.java`: 97, 131, 223, 658, 662
- `device/service/DeviceCreation.java`: 24
- `device/service/DeviceCreationTransaction.java`: 47, 81, 87
- `device/service/DeviceDeletionService.java`: 60, 69, 191, 213
- `device/service/DeviceService.java`: 242
- `device/service/EnergyMeterRegistry.java`: 50, 69, 98, 101, 205
- `device/service/InternalDeviceQueries.java`: 54, 69, 74, 101
- `device/service/PositionSourceReads.java`: 51, 62, 76, 80
- `device/service/WorkspaceSourceReads.java`: 57
- `device/variable/application/VariableBindings.java`: 82, 100, 117, 131, 145
- `device/variable/application/VariableDefaults.java`: 44
- `device/variable/application/VariableDefinitions.java`: 80, 103, 128, 134, 195, 200, 208
- `device/variable/application/VariableRetentionGuard.java`: 31, 57
- `device/variable/application/VariableRollouts.java`: 66

### identity-service (3)

- `identity/service/DeviceAccountLifecycleClient.java`: 40
- `identity/service/RecoveryMail.java`: 66
- `identity/service/RecoveryMailCipher.java`: 47

### ingestion-service (1)

- `ingestion/service/HorizontalScaleSmokeOperations.java`: 86

### simulator-service (13)

- `simulator/service/SimulationProfileService.java`: 42, 59, 121
- `simulator/service/SimulationUserAccess.java`: 37, 42, 47, 58
- `simulator/service/VehicleSimulationTarget.java`: 41, 43, 63, 76, 89, 97

### telemetry-service (18)

- `telemetry/repository/DashboardTelemetryRepository.java`: 129
- `telemetry/repository/EnergyReadingRepository.java`: 55, 85
- `telemetry/service/DashboardEvidenceReads.java`: 43, 74
- `telemetry/service/EnergyPeriodReadService.java`: 615, 633
- `telemetry/service/PositionReads.java`: 98, 124
- `telemetry/service/TelemetryAccessService.java`: 40, 53, 58, 68, 91, 94, 100, 102, 104

## Collaborators created with new

Candidates. Value objects and classes built in a configuration class are acceptable. Total: 54.

### ai-agent-service (11)

- `aiagent/nativeops/NativeTableWorkflow.java`:244 `prepare: new PlanningInputGuard`
- `aiagent/orchestration/collaboration/NameConsultation.java`:139 `run: new ConsultationPolicy`
- `aiagent/orchestration/plan/IntentOrchestration.java`:106 `IntentOrchestration: new IntentReviewLifecycle`
- `aiagent/orchestration/plan/IntentOrchestration.java`:107 `IntentOrchestration: new ConfirmedInputs`
- `aiagent/orchestration/plan/IntentOrchestration.java`:143 `submit: new PlanningInputGuard`
- `aiagent/orchestration/plan/IntentPlanActions.java`:47 `IntentPlanActions: new IntentReviewLifecycle`
- `aiagent/orchestration/plan/IntentPlanActions.java`:156 `confirmationGraph: new ConfirmedInputs`
- `aiagent/orchestration/plan/IntentReviewLifecycle.java`:32 `IntentReviewLifecycle: new ConfirmedInputs`
- `aiagent/security/JwtIdentityService.java`:15 `JwtIdentityService: new JwtAccessTokenService`
- `aiagent/service/DashboardCreationCompiler.java`:79 `DashboardCreationCompiler: new DashboardCompositionCompiler`
- `aiagent/service/ToolExecutor.java`:43 `ToolExecutor: new com.voltcanary.aiagent.nativeops.NativeOwnerClient`

### alert-service (5)

- `alert/configurable/adapter/EvidencePolicySql.java`:127 `policy: new EvidencePolicy`
- `alert/notification/provider/TelegramNotificationProviderAdapter.java`:208 `requestFactory: new SimpleClientHttpRequestFactory`
- `alert/notification/provider/WebhookNotificationProviderAdapter.java`:107 `requestFactory: new SimpleClientHttpRequestFactory`
- `alert/service/AlertAccessService.java`:271 `workspaceAction: new com.voltcanary.alert.client.WorkspaceGrantClient`
- `alert/service/VariableRuleValidation.java`:39 `VariableRuleValidation: new JdkClientHttpRequestFactory`

### analytics-service (17)

- `analytics/producer/AnalyticsOutboxPublisher.java`:36 `AnalyticsOutboxPublisher: new com.voltcanary.common.web.JdbcOutboxPublisher`
- `analytics/service/MlDeploymentPolicyService.java`:188 `upsertPolicy: new MlDeploymentPolicy`
- `analytics/service/MlFeatureInputReader.java`:72 `captureRows: new MlFeatureInputs`
- `analytics/service/MlFeatureInputReader.java`:98 `captureRows: new MlFeatureInputs`
- `analytics/service/MlHorizonLabelGenerationService.java`:65 `MlHorizonLabelGenerationService: new MlHorizonLabelPolicy`
- `analytics/variable/VariableRuleTelemetry.java`:31 `VariableRuleTelemetry: new JdkClientHttpRequestFactory`
- `analytics/vcl/adapter/NativeDatasetSnapshots.java`:44 `NativeDatasetSnapshots: new OwnerRequestFactory`
- `analytics/vcl/adapter/ReviewedRuleCutovers.java`:186 `ReviewedRuleCutovers: new JdbcCompilationBundleStore`
- `analytics/vcl/adapter/ReviewedRuleCutovers.java`:189 `ReviewedRuleCutovers: new JdbcKeyedStateStore`
- `analytics/vcl/adapter/ReviewedRuleCutovers.java`:201 `ReviewedRuleCutovers: new VclCompiler`
- `analytics/vcl/adapter/ReviewedRuleCutovers.java`:233 `ReviewedRuleCutovers: new ReviewedRuleLifecycle`
- `analytics/vcl/adapter/WorkerCircleReads.java`:41 `WorkerCircleReads: new JdbcCompilationBundleStore`
- `analytics/vcl/adapter/WorkerDatasetAsOfReads.java`:61 `WorkerDatasetAsOfReads: new JdbcCompilationBundleStore`
- `analytics/vcl/adapter/WorkerGrantReads.java`:38 `WorkerGrantReads: new JdbcCompilationBundleStore`
- `analytics/vcl/adapter/WorkerPolicyReads.java`:41 `WorkerPolicyReads: new JdbcCompilationBundleStore`
- `analytics/vcl/adapter/WorkerSourceCaptureReads.java`:46 `WorkerSourceCaptureReads: new JdbcCompilationBundleStore`
- `analytics/vcl/adapter/WorkerStartCheckpoints.java`:40 `WorkerStartCheckpoints: new JdbcCompilationBundleStore`

### api-gateway (1)

- `gateway/filter/JwtAuthenticationGlobalFilter.java`:49 `JwtAuthenticationGlobalFilter: new JwtAccessTokenService`

### dashboard-service (4)

- `dashboard/adapter/HttpDashboardCapabilityEvidence.java`:39 `HttpDashboardCapabilityEvidence: new SimpleClientHttpRequestFactory`
- `dashboard/adapter/HttpDashboardOwnership.java`:60 `HttpDashboardOwnership: new JwtAccessTokenService`
- `dashboard/adapter/HttpTemplateDeviceCatalogue.java`:23 `HttpTemplateDeviceCatalogue: new SimpleClientHttpRequestFactory`
- `dashboard/query/QueryReadScheduler.java`:37 `field: new java.util.concurrent.ThreadPoolExecutor.AbortPolicy`

### device-service (2)

- `device/event/DeviceOutboxPublisher.java`:32 `DeviceOutboxPublisher: new com.voltcanary.common.web.JdbcOutboxPublisher`
- `device/security/AuthenticatedUserResolver.java`:25 `AuthenticatedUserResolver: new JwtAccessTokenService`

### identity-service (2)

- `identity/security/JwtService.java`:18 `JwtService: new JwtAccessTokenService`
- `identity/service/IdentityOutboxPublisher.java`:32 `IdentityOutboxPublisher: new com.voltcanary.common.web.JdbcOutboxPublisher`

### ingestion-service (3)

- `ingestion/adapter/opcua/OpcUaTelemetryAdapter.java`:57 `startSubscription: new SinkForwardingValueChangeHandler`
- `ingestion/connector/BoundedConnectorTasks.java`:41 `pool: new ThreadPoolExecutor.AbortPolicy`
- `ingestion/source/ProcessingReconciliation.java`:28 `ProcessingReconciliation: new JdkClientHttpRequestFactory`

### simulator-service (1)

- `simulator/sender/MqttTelemetrySender.java`:61 `client: new MqttClient`

### telemetry-service (8)

- `telemetry/adapter/PositionSourceAccess.java`:25 `PositionSourceAccess: new JdkClientHttpRequestFactory`
- `telemetry/adapter/VariableSourceAccess.java`:23 `VariableSourceAccess: new JdkClientHttpRequestFactory`
- `telemetry/controller/VariableTelemetryController.java`:43 `field: new VariableEvaluator`
- `telemetry/producer/TelemetryOutboxPublisher.java`:32 `TelemetryOutboxPublisher: new com.voltcanary.common.web.JdbcOutboxPublisher`
- `telemetry/service/EnergyPeriodReadService.java`:548 `device: new Policy`
- `telemetry/service/EnergyPeriodReadService.java`:570 `device: new Policy`
- `telemetry/variable/ProcessingReconciliation.java`:39 `ProcessingReconciliation: new JdkClientHttpRequestFactory`
- `telemetry/variable/VariableTelemetry.java`:32 `field: new VariableEvaluator`

## ObjectMapper created outside configuration

Field declarations are counted next to their initializer, so one mapper can appear twice. Total: 59.

### ai-agent-service (14)

- `aiagent/adapter/ExistingModelAvailability.java`: 46
- `aiagent/orchestration/context/ContextLoading.java`: 79, 166, 184, 254, 259
- `aiagent/orchestration/contract/SkillRegistry.java`: 408
- `aiagent/service/AuthorizedPlanningContext.java`: 283
- `aiagent/service/CreationTaskPlanning.java`: 213
- `aiagent/service/DashboardPlanningContext.java`: 132, 219, 260
- `aiagent/service/ToolExecutor.java`: 47, 66

### alert-service (1)

- `alert/configurable/adapter/WorkerGrantScopeAuthority.java`: 217

### analytics-service (15)

- `analytics/controller/ReviewedRuleCutoversController.java`: 32, 32
- `analytics/ml/MlClient.java`: 30, 30
- `analytics/service/MlFeaturePartitions.java`: 39
- `analytics/vcl/CompilationBundle.java`: 21, 21
- `analytics/vcl/KeyedStateStore.java`: 65, 65
- `analytics/vcl/adapter/NativeDatasetSnapshots.java`: 36, 36
- `analytics/vcl/adapter/ReviewedWindowCorrections.java`: 28, 28
- `analytics/vcl/adapter/SourceCaptureSnapshots.java`: 72
- `analytics/vcl/adapter/WorkerSourceCaptureReads.java`: 214

### common-vcl (10)

- `vcl/VclCoverageSearch.java`: 18, 18
- `vcl/VclDatasetDescriptions.java`: 12, 12
- `vcl/VclObservationPage.java`: 33
- `vcl/VclObservationRead.java`: 30
- `vcl/VclParser.java`: 40
- `vcl/VclSourceBindingDescription.java`: 26
- `vcl/VclSourceNormalization.java`: 14, 14

### device-service (17)

- `device/configurable/adapter/HttpSourceCaptureJournal.java`: 18
- `device/configurable/adapter/JdbcCollectionReviews.java`: 31, 31
- `device/configurable/adapter/JdbcSourceBindingCatalog.java`: 129
- `device/configurable/adapter/NativeCatalogReadiness.java`: 19, 19
- `device/configurable/adapter/NativeHistoryCapture.java`: 19
- `device/configurable/adapter/NativeImportPlans.java`: 28
- `device/configurable/adapter/NativeQuerySnapshots.java`: 29, 29
- `device/configurable/adapter/NativeReferenceGuards.java`: 18, 18
- `device/configurable/adapter/NativeSnapshotAsOf.java`: 44
- `device/configurable/application/NativeRowWorkflows.java`: 45, 45
- `device/configurable/domain/SourceBindingDefinition.java`: 23, 23

### ingestion-service (2)

- `ingestion/source/SourceBindingPins.java`: 13, 13

## Loops with a query or a remote call inside

Unfiltered candidates, including confirmed false positives. Use findings.md for the confirmed list. Total: 152.

### ai-agent-service (33)

- `aiagent/adapter/ExistingOrchestrationReceipts.java`: 67 `inspect: plans.actionResults`
- `aiagent/adapter/JdbcAssistantTraces.java`: 303 `reconcile: jdbc.query`, 312 `reconcile: jdbc.query`
- `aiagent/adapter/JdbcDashboardTasks.java`: 245 `recoverInterrupted: jdbc.query`
- `aiagent/adapter/JdbcIntentPlanStore.java`: 243 `beginInTransaction: jdbc.update`, 249 `beginInTransaction: jdbc.update`, 773 `commitInTransaction: jdbc.update`, 792 `commitInTransaction: jdbc.queryForObject`, 806 `commitInTransaction: jdbc.queryForObject`, 813 `commitInTransaction: jdbc.update`, 832 `commitInTransaction: jdbc.update`
- `aiagent/conversation/ConversationStore.java`: 311 `reconcile: jdbc.update`, 353 `reconcile: jdbc.queryForObject`
- `aiagent/devicegroup/DeviceGroupPrimaryDomain.java`: 145 `addCreatedDevices: reviews.actionResults`
- `aiagent/orchestration/collaboration/ConsultationContracts.java`: 210 `assignedEvidence: reads.slots`
- `aiagent/orchestration/collaboration/ConsultationPolicy.java`: 487 `childResults: reads.authorityEpoch`, 488 `childResults: reads.slots`, 496 `childResults: reads.artifacts`
- `aiagent/orchestration/context/BoundedSkillRequests.java`: 337 `step: plans.request`, 421 `continueStep: plans.read`
- `aiagent/service/AiAgentOrchestrator.java`: 320 `execute: planStore.actionRetried`, 321 `execute: planStore.actionStarted`, 329 `execute: PlanStore.actionKey`, 348 `execute: planStore.actionFinished`
- `aiagent/service/AiModelProviderService.java`: 238 `unsetDefaultProviders: providerRepository.findByAccountIdAndDefaultPro`, 243 `unsetDefaultProviders: providerRepository.save`
- `aiagent/service/AuthorizedPlanningContext.java`: 466 `existingDevices: devices.get`
- `aiagent/service/CreationTaskPlanning.java`: 164 `prepare: restore.apply`, 227 `prepare: restore.apply`
- `aiagent/service/DashboardReviewHistory.java`: 69 `ancestors: store.context`, 82 `ancestors: store.find`
- `aiagent/service/PlanStore.java`: 123 `saveChecked: jdbc.update`, 134 `saveChecked: jdbc.update`

### alert-service (13)

- `alert/configurable/adapter/HttpGrantScopeAuthority.java`: 48 `validate: reads.sourceBinding`, 91 `validate: reads.dataset`
- `alert/configurable/adapter/WorkerGrantScopeAuthority.java`: 67 `validate: reads.workerSourceCapture`, 126 `validate: reads.workerDatasetDescription`
- `alert/notification/application/NotificationAttemptService.java`: 166 `claimNext: attemptRepository.claim`, 175 `claimNext: attemptRepository.findById`
- `alert/service/AlertEscalationWrites.java`: 75 `escalateSeverity: alertRepository.lockById`, 77 `escalateSeverity: entityManager.refresh`, 79 `escalateSeverity: alertEventRepository.existsByAlertIdAndEventType`
- `alert/service/AlertMaintenanceSuppressionService.java`: 84 `autoResolveOverlappingAlerts: alertRepository.findSuppressibleOverlapp`, 91 `autoResolveOverlappingAlerts: suppressionRepository.existsByAlertIdAnd`, 104 `autoResolveOverlappingAlerts: alertRepository.save`
- `alert/service/AlertReadQueries.java`: 137 `grouped: entityManager.createQuery`

### analytics-service (40)

- `analytics/service/AnalyticsInputReader.java`: 72 `read: telemetry.readings`, 89 `read: telemetry.readings`
- `analytics/service/DeviceHistoryDeletion.java`: 26 `purgeSources: jdbc.update`, 27 `purgeSources: jdbc.update`, 78 `close: jdbc.update`
- `analytics/service/MlDatasetLabelReadinessService.java`: 75 `labelReadiness: maintenanceOutcomeRepository.findByAccountAndObservedR`, 87 `labelReadiness: maintenanceWindowRepository.findActiveOverlapping`
- `analytics/service/MlDatasetMetricCoverage.java`: 61 `metricMetadataByDevice: telemetryClient.metrics`, 141 `metricCoverage: telemetryClient.readings`
- `analytics/service/MlDatasetTimeline.java`: 44 `timeline: maintenanceWindowRepository.findActiveOverlapping`
- `analytics/service/MlDatasetValidationService.java`: 82 `validateTelemetry: maintenanceWindowRepository.findActiveOverlapping`, 107 `validateTelemetry: telemetryClient.readings`
- `analytics/service/MlFeatureInputReader.java`: 91 `captureRows: imported.findByImportedFileIdOrderBySourceRowNumber`
- `analytics/service/MlTrainingLeases.java`: 48 `claim: repository.saveAndFlush`, 49 `claim: entityManager.detach`
- `analytics/variable/VariableRuleEvaluation.java`: 72 `evaluate: rules.effectiveRulesStrict`
- `analytics/variable/VariableRuleTelemetry.java`: 79 `samples: telemetry.get`
- `analytics/vcl/adapter/JdbcKeyedCorrections.java`: 318 `correctedWindows: JdbcKeyedStateStore.require`, 368 `registeredWindows: JdbcKeyedStateStore.require`
- `analytics/vcl/adapter/JdbcKeyedDelivery.java`: 116 `pendingAlerts: JdbcKeyedStateStore.require`
- `analytics/vcl/adapter/JdbcKeyedDiscovery.java`: 141 `sessionCandidates: JdbcKeyedStateStore.require`
- `analytics/vcl/adapter/JdbcPausedRuleState.java`: 76 `pendingSustained: JdbcKeyedStateStore.require`, 123 `pausedSustained: JdbcKeyedStateStore.require`, 259 `pausedWindows: JdbcKeyedStateStore.require`
- `analytics/vcl/adapter/RuleCompilationSnapshots.java`: 537 `consumeDueWindows: store.dueTimers`
- `analytics/vcl/adapter/RuleIntervalPreparation.java`: 233 `stageIntervalWindows: store.registeredWindows`
- `analytics/vcl/adapter/WorkerDueWindows.java`: 124 `drain: jdbc.pendingSustained`
- `analytics/vcl/adapter/WorkerPausedWindows.java`: 33 `poll: store.closePausedWindow`, 54 `poll: store.closePausedSustained`
- `analytics/vcl/adapter/WorkerRuleCompilationSnapshots.java`: 124 `openPage: store.advanceOpeningCheckpoint`, 283 `openObservation: store.hasCommittedState`, 284 `openObservation: store.drainingOccurrence`, 356 `openObservation: store.registeredWindows`, 391 `openObservation: store.correctedWindows`, 418 `reconsiderSessions: store.sessionCandidates`, 420 `reconsiderSessions: store.inspect`, 427 `reconsiderSessions: store.inputReceipt`, 441 `reconsiderSessions: store.acquire`, 472 `reconsiderSessions: store.commitSession`
- `analytics/vcl/adapter/WorkerWindowAlertDelivery.java`: 78 `poll: store.deliverAlert`

### dashboard-service (4)

- `dashboard/application/DefinitionBindings.java`: 60 `requireAuthorized: reads.scope`
- `dashboard/query/WidgetScopeResolver.java`: 188 `capabilities: reads.scopeForAction`, 237 `load: reads.scope`
- `dashboard/sharing/DashboardAudienceRepository.java`: 95 `audience: jdbc.update`

### device-service (37)

- `device/business/BusinessResourceAuthorization.java`: 89 `subset: devices.findByIdAndAccountId`
- `device/commercial/Agreements.java`: 154 `provision: jdbc.queryForList`, 168 `provision: jdbc.queryForList`, 176 `provision: jdbc.queryForObject`, 182 `provision: jdbc.update`, 239 `insert: jdbc.update`
- `device/configurable/adapter/JdbcSourceBindingCatalog.java`: 86 `record: jdbc.update`, 346 `identities: jdbc.query`
- `device/configurable/domain/NativeAccessPolicy.java`: 113 `json: reads.add`
- `device/metrics/DeviceOperationalMetrics.java`: 31 `bindGauges: repository.countByStatus`, 39 `bindGauges: repository.countByDeviceTypeId`, 49 `bindGauges: repository.countByProtocol`, 57 `bindGauges: repository.countByStatus`
- `device/service/DataSourceService.java`: 404 `exists: accountRepository.findById`, 411 `exists: dataSourceRepository.findByDeviceId`
- `device/service/DeviceDeletionCoordinator.java`: 62 `resume: jdbc.queryForList`, 88 `resume: jdbc.update`, 108 `resume: jdbc.update`, 115 `resume: jdbc.update`
- `device/service/DeviceDeletionFinalization.java`: 25 `complete: jdbc.update`, 37 `complete: jdbc.update`
- `device/service/DeviceDeletionService.java`: 132 `retire: sources.save`
- `device/service/LocationHierarchy.java`: 32 `validate: jdbc.query`
- `device/service/MaintenanceOperationService.java`: 111 `create: windowRepository.save`, 175 `update: windowRepository.save`, 194 `update: windowRepository.save`, 214 `update: windowRepository.save`, 260 `cancel: windowRepository.findByOperationIdOrderByStartAtAsc`, 267 `cancel: windowRepository.save`, 313 `finishNow: windowRepository.findByOperationIdOrderByStartAtAsc`, 323 `finishNow: windowRepository.save`
- `device/service/PositionSourceReads.java`: 74 `fleet: devices.existsByIdAndAccountUserId`
- `device/variable/application/VariableBundles.java`: 39 `rebuild: variables.revision`
- `device/variable/application/VariableRollouts.java`: 109 `create: store.insert`
- `device/workspace/OrganizationPermissionRepository.java`: 30 `replace: jdbc.update`
- `device/workspace/ResourceGrantRepository.java`: 184 `devices: jdbc.query`, 194 `devices: jdbc.query`

### identity-service (2)

- `identity/service/IdentityLifecycleReconciliationJob.java`: 63 `reconcileBatch: deviceAccountLifecycleClient.findAccountStatus`
- `identity/workspace/WorkspaceRepository.java`: 187 `addTeam: jdbc.update`

### ingestion-service (1)

- `ingestion/service/HorizontalScaleSmokeOperations.java`: 97 `sourceReadiness: configStore.get`

### simulator-service (1)

- `simulator/runner/SimulationRunManager.java`: 304 `stopExpiredActiveRuns: commercial.require`

### telemetry-service (21)

- `telemetry/controller/VehicleFleetController.java`: 56 `latest: reads.latest`
- `telemetry/observation/ObservationReconciliation.java`: 27 `reconcile: jdbc.queryForList`, 44 `reconcile: jdbc.update`
- `telemetry/service/DeviceHistoryDeletion.java`: 49 `close: jdbc.update`, 52 `close: jdbc.update`
- `telemetry/service/TelemetryEventProcessor.java`: 368 `persistQualityFlags: qualityFlagRepository.save`
- `telemetry/service/TelemetryEvidenceService.java`: 45 `readings: measurements.latestLive`, 48 `readings: measurements.nextSourceMetric`
- `telemetry/service/TelemetryFieldReads.java`: 41 `latest: readings.findTop100ByDeviceIdOrderByRecordedAtDesc`
- `telemetry/service/TelemetryQueryService.java`: 119 `latestMeasurements: measurementRepository.findByDeviceIdAndTimestamp`, 243 `getMetrics: measurementRepository.findUnit`, 270 `aggregateSeries: measurementRepository.findSeriesRaw`
- `telemetry/service/TrialRetention.java`: 22 `expire: authority.retention`, 24 `expire: jdbc.update`, 30 `expire: jdbc.update`
- `telemetry/variable/PendingVariableEvents.java`: 62 `retryPending: jdbc.query`, 85 `retryPending: jdbc.update`, 94 `retryPending: jdbc.update`
- `telemetry/variable/ProcessingBundles.java`: 95 `projectCatalogue: jdbc.update`, 100 `projectCatalogue: jdbc.update`
- `telemetry/variable/ProcessingReconciliation.java`: 74 `reconcile: jdbc.update`

## Status values compared as text

Heuristic: some are codes of an external format, which may stay text at the boundary. Total: 327.

### ai-agent-service (93)

- `aiagent/adapter/BudgetedEmbedding.java`: 264
- `aiagent/adapter/JdbcAssistantTraces.java`: 125, 125, 326, 328, 345
- `aiagent/adapter/JdbcIntentPlanStore.java`: 502
- `aiagent/adapter/PrimaryModelTransport.java`: 247
- `aiagent/adapter/PrimaryOrchestrationJournal.java`: 52
- `aiagent/adapter/PrimaryPlannerProjection.java`: 643
- `aiagent/adapter/PrimaryPromptProjection.java`: 51, 64, 124, 124
- `aiagent/adapter/PrivateKnowledgeSearchLoader.java`: 197
- `aiagent/adapter/springai/SpringAiConversationContext.java`: 50
- `aiagent/controller/AssistantRequirementsController.java`: 65
- `aiagent/conversation/AssistantConversations.java`: 108
- `aiagent/llm/adapter/SpringAiPlanAdapter.java`: 71
- `aiagent/nativeops/NativeOwnerClient.java`: 374
- `aiagent/nativeops/NativeTableWorkflow.java`: 216
- `aiagent/orchestration/collaboration/ConsultationContracts.java`: 131, 146, 159, 177, 183
- `aiagent/orchestration/collaboration/ConsultationPolicy.java`: 70, 349, 350, 351, 352, 353, 434
- `aiagent/orchestration/collaboration/ConsultationPrompt.java`: 98
- `aiagent/orchestration/collaboration/ConsultationWorker.java`: 335, 478
- `aiagent/orchestration/collaboration/NameConsultation.java`: 71
- `aiagent/orchestration/collaboration/RequirementAnswers.java`: 46, 57, 67
- `aiagent/orchestration/plan/IntentOrchestration.java`: 496
- `aiagent/orchestration/plan/IntentPlanActions.java`: 338
- `aiagent/orchestration/plan/IntentPreparationFailures.java`: 82
- `aiagent/orchestration/plan/IntentStepTransitions.java`: 48
- `aiagent/orchestration/plan/PlanQuestions.java`: 80
- `aiagent/orchestration/plan/RequirementPlanEdits.java`: 143
- `aiagent/orchestration/plan/RoutedIntentModels.java`: 361
- `aiagent/orchestration/routing/ProviderProposalNormalizer.java`: 88
- `aiagent/orchestration/routing/RoutedModelCalls.java`: 288
- `aiagent/service/AuthorizedPlanningContext.java`: 81
- `aiagent/service/CreationReconciliation.java`: 31
- `aiagent/service/CreationTaskPlanning.java`: 72, 136, 167
- `aiagent/service/DashboardCapabilityContext.java`: 96
- `aiagent/service/DashboardCompositionCompiler.java`: 208
- `aiagent/service/DashboardCompositionRepair.java`: 24, 36
- `aiagent/service/DashboardCreationCompiler.java`: 428
- `aiagent/service/DashboardCreationExecutor.java`: 42
- `aiagent/service/DashboardIntentEdits.java`: 180, 181, 181, 187
- `aiagent/service/DashboardPlanningContext.java`: 349
- `aiagent/service/DashboardSkillContract.java`: 232
- `aiagent/service/DashboardVehicleFields.java`: 25
- `aiagent/service/DeviceCreationCompiler.java`: 179
- `aiagent/service/DeviceSetupExecutor.java`: 56, 57, 218
- `aiagent/service/PlanClarifications.java`: 177
- `aiagent/service/PrimaryCommandPreparation.java`: 229, 239, 240
- `aiagent/service/PrimaryDashboardVerification.java`: 125, 159, 160
- `aiagent/service/PrimaryDomainPreparation.java`: 396
- `aiagent/service/RuleBasedPlanning.java`: 454
- `aiagent/trace/AssistantTrace.java`: 212
- `aiagent/vehicle/VehicleMonitoringDraft.java`: 30, 58, 64
- `aiagent/vehicle/VehicleMonitoringExecutor.java`: 32, 39, 41, 63
- `aiagent/vehicle/VehiclePrimaryDomain.java`: 163, 201, 244, 246, 284

### alert-service (24)

- `alert/configurable/adapter/HttpRuleAccountAuthority.java`: 72
- `alert/configurable/application/AutomationGrantRequests.java`: 28
- `alert/configurable/application/EvidencePolicyRequests.java`: 26
- `alert/configurable/application/RuleReservationRequests.java`: 28
- `alert/controller/ConfigurableRuleErrors.java`: 38, 39, 40, 47, 56, 57, 58, 62, 73
- `alert/notification/provider/TelegramNotificationProviderAdapter.java`: 119
- `alert/repository/DashboardIncidentRepository.java`: 86
- `alert/service/AlertCreationWrites.java`: 288, 289, 290, 297, 298, 299, 306, 307, 308

### analytics-service (95)

- `analytics/controller/ReviewedRuleCutoversController.java`: 182, 186, 187, 188, 195
- `analytics/domain/MlLifecycleFilter.java`: 21
- `analytics/ml/MlInferenceRequest.java`: 314, 333
- `analytics/recommendation/RecommendationGenerator.java`: 17, 28
- `analytics/risk/RiskScoreCalculator.java`: 35, 36
- `analytics/service/AnalyticsMlRecommendationService.java`: 68, 68
- `analytics/service/MlFeatureSnapshotLifecycleService.java`: 40, 91
- `analytics/service/MlTrainingService.java`: 80
- `analytics/service/MlTrainingWorker.java`: 137
- `analytics/variable/VariableRuleEvaluation.java`: 149
- `analytics/vcl/CompilationBundle.java`: 196
- `analytics/vcl/DurableDurationWitness.java`: 324, 359, 364
- `analytics/vcl/DurableWindowSession.java`: 130, 208
- `analytics/vcl/DurableZoneSession.java`: 124, 253
- `analytics/vcl/RuleDeploymentPolicy.java`: 14, 16, 48, 48, 52, 54, 54, 73
- `analytics/vcl/ScalarValue.java`: 77
- `analytics/vcl/VclDurationWitnessKernel.java`: 462, 463
- `analytics/vcl/VclIntervalUnionKernel.java`: 175, 176, 187, 188
- `analytics/vcl/VclIntervalUnionPlan.java`: 281, 282
- `analytics/vcl/VclScalarEvaluator.java`: 337
- `analytics/vcl/VclWindowAggregateKernel.java`: 367
- `analytics/vcl/VclWindowPlan.java`: 60, 61, 62
- `analytics/vcl/VclWindowSessionKernel.java`: 389
- `analytics/vcl/VclZoneSessionKernel.java`: 201
- `analytics/vcl/adapter/AutomationGrantSnapshots.java`: 67
- `analytics/vcl/adapter/DurableJournalWindow.java`: 422, 423
- `analytics/vcl/adapter/IntervalWindowSchedule.java`: 136
- `analytics/vcl/adapter/JdbcKeyedDiscovery.java`: 171, 182
- `analytics/vcl/adapter/JdbcPausedRuleState.java`: 363
- `analytics/vcl/adapter/NativeAsOfOwner.java`: 184, 208
- `analytics/vcl/adapter/NativeDatasetDependencies.java`: 64
- `analytics/vcl/adapter/NativeDatasetSnapshots.java`: 139
- `analytics/vcl/adapter/ReviewedRuleCompilation.java`: 196, 348
- `analytics/vcl/adapter/ReviewedRuleLifecycle.java`: 56, 111
- `analytics/vcl/adapter/ReviewedWindowCorrections.java`: 141, 224
- `analytics/vcl/adapter/RuleCompilationSnapshot.java`: 255, 261
- `analytics/vcl/adapter/RuleIntervalPreparation.java`: 826, 827, 882
- `analytics/vcl/adapter/RuleJournalWindowBatch.java`: 171, 307, 387, 475, 638
- `analytics/vcl/adapter/RuleSessionPreparation.java`: 327
- `analytics/vcl/adapter/WorkerCircleReads.java`: 67, 95
- `analytics/vcl/adapter/WorkerGrantReads.java`: 65, 104
- `analytics/vcl/adapter/WorkerIntervalFinalization.java`: 294, 458
- `analytics/vcl/adapter/WorkerPolicyReads.java`: 78, 121
- `analytics/vcl/adapter/WorkerSessionFinalization.java`: 205, 402
- `analytics/vcl/adapter/WorkerSourceCaptureReads.java`: 404
- `analytics/vcl/adapter/WorkerStartCheckpoints.java`: 307
- `analytics/vcl/adapter/WorkerWindowAlertDelivery.java`: 182, 183, 224, 225

### common-vcl (3)

- `vcl/VclAutomationGrantDescription.java`: 81
- `vcl/VclEvidencePolicyDescription.java`: 47
- `vcl/VclGraphCompiler.java`: 377

### common-web (1)

- `common/web/InternalTelemetryFilter.java`: 38

### dashboard-service (32)

- `dashboard/adapter/HttpDashboardCapabilityEvidence.java`: 103
- `dashboard/adapter/HttpDashboardEvidenceReads.java`: 308, 309, 328, 329
- `dashboard/adapter/HttpTemplateDeviceCatalogue.java`: 60
- `dashboard/application/DashboardCapabilityResolution.java`: 103
- `dashboard/controller/DashboardErrorHandler.java`: 34, 35, 36, 37, 43, 44, 45, 46
- `dashboard/query/DashboardEvidenceExecution.java`: 446, 447, 448, 449
- `dashboard/query/NativeDashboardRows.java`: 19, 27
- `dashboard/query/NativeDatasetDependencies.java`: 38
- `dashboard/query/WidgetEvidenceProjection.java`: 341
- `dashboard/query/WidgetQueryPreparation.java`: 176, 397
- `dashboard/sharing/DashboardSharing.java`: 185, 231, 323
- `dashboard/templates/DashboardCompositionPreparation.java`: 467
- `dashboard/templates/DashboardTemplateLayout.java`: 46, 46
- `dashboard/templates/DashboardTemplatePreparation.java`: 123

### device-service (57)

- `device/configurable/adapter/JdbcNativeHistoryLeases.java`: 121
- `device/configurable/adapter/JdbcNativeHistoryRows.java`: 546
- `device/configurable/adapter/JdbcNativeRowQueries.java`: 498
- `device/configurable/adapter/JdbcNativeSharedRowChanges.java`: 88
- `device/configurable/adapter/JdbcSourceBindingCatalog.java`: 189, 259
- `device/configurable/adapter/NativeCatalogReadiness.java`: 96, 96, 96, 97, 97, 98, 98, 98, 99, 99, 101, 101, 106, 113
- `device/configurable/adapter/NativeHistoryCatalog.java`: 46, 65, 65, 66, 67, 68, 69, 70, 70, 74
- `device/configurable/adapter/NativeHistoryEvidence.java`: 70, 80, 81
- `device/configurable/adapter/NativeRowCodec.java`: 165
- `device/configurable/adapter/NativeSchemaMigrationPlans.java`: 145
- `device/configurable/application/NativeCollectionReviews.java`: 131
- `device/configurable/application/NativeReviewRequests.java`: 25
- `device/configurable/application/NativeReviewRouting.java`: 23
- `device/configurable/application/NativeRowWorkflows.java`: 52, 115, 116
- `device/configurable/domain/NativeSchemaMapping.java`: 68
- `device/controller/CircleFeaturesController.java`: 111, 112, 113, 114
- `device/controller/DatasetErrors.java`: 42, 62, 76, 77, 78, 107, 118
- `device/controller/NativeCollectionReviewsController.java`: 38
- `device/service/EnergyMeterRegistry.java`: 137, 141
- `device/service/PositionSourceReads.java`: 79

### simulator-service (17)

- `simulator/generator/AnomalyInjector.java`: 19, 22
- `simulator/generator/SimulationGeneratorSelection.java`: 15
- `simulator/runner/SimulationRunManager.java`: 202, 440
- `simulator/service/VehicleSimulationTarget.java`: 52, 84, 85, 86
- `simulator/yaml/SimulationTemplates.java`: 21, 21, 31
- `simulator/yaml/SimulationYamlValidator.java`: 77, 88
- `simulator/yaml/VehicleGpsYamlValidation.java`: 116, 132, 138

### telemetry-service (5)

- `telemetry/domain/EnergyPeriodCalculator.java`: 178
- `telemetry/observation/ObservationProjection.java`: 100, 101
- `telemetry/service/EnergyPeriodReadService.java`: 354
- `telemetry/vehicle/ReviewedVehicleMonitoring.java`: 178

## Broad catch that drops the exception

Lines where `Exception`, `RuntimeException` or `Throwable` is caught and its cause is neither logged nor passed on. Some do this on purpose, to keep private data out of logs. Total: 133.

### ai-agent-service (26)

- `aiagent/adapter/PrimaryModelTransport.java`: 728 `record`
- `aiagent/adapter/springai/SpringAiModels.java`: 34 `close`
- `aiagent/conversation/AssistantConversations.java`: 231 `hash`
- `aiagent/conversation/ConversationStore.java`: 460 `executionText`
- `aiagent/nativeops/NativeOwnerClient.java`: 301 `confirmMapping`, 337 `inspectMapping`
- `aiagent/nativeops/NativeTableExecutor.java`: 289 `committed`
- `aiagent/nativeops/NativeTableWorkflow.java`: 190 `capabilities`
- `aiagent/orchestration/plan/IntentOrchestration.java`: 685 `compile`
- `aiagent/orchestration/plan/IntentPreparationFailures.java`: 69 `resolve`
- `aiagent/orchestration/routing/BudgetedModelCalls.java`: 392 `outcome`
- `aiagent/security/JwtIdentityService.java`: 39 `parseBearerToken`
- `aiagent/service/ActionExecutionBoundary.java`: 51 `run`
- `aiagent/service/AiModelProviderService.java`: 250 `parseProviderType`
- `aiagent/service/WidgetCatalogueSearch.java`: 129 `search`
- `aiagent/trace/AssistantBoundaryObservationAspect.java`: 33 `observe`, 41 `observe`, 48 `observe`, 53 `observe`
- `aiagent/trace/AssistantTrace.java`: 170 `close`, 184 `close`
- `aiagent/trace/LocalModelCapture.java`: 63 `interceptor`, 71 `interceptor`, 106 `write`
- `aiagent/trace/TracePayload.java`: 63 `encode`, 72 `decode`

### alert-service (11)

- `alert/configurable/adapter/WindowAlertProposal.java`: 182 `parse`
- `alert/configurable/application/AutomationGrantReviews.java`: 150 `apply`, 240 `revoke`, 243 `revoke`
- `alert/configurable/application/EvidencePolicyReviews.java`: 154 `apply`
- `alert/configurable/domain/AutomationGrantScope.java`: 44 `parse`
- `alert/notification/application/NotificationPreferenceService.java`: 230 `validateZone`
- `alert/notification/provider/TelegramNotificationProviderAdapter.java`: 172 `providerMessageId`
- `alert/observability/AlertOperationalMetrics.java`: 102 `count`, 122 `oldestNotificationAgeSeconds`
- `alert/service/VariableRuleValidation.java`: 141 `validate`

### analytics-service (26)

- `analytics/controller/MlDatasetController.java`: 335 `parseUserId`
- `analytics/controller/MlLabelController.java`: 135 `parseUserId`
- `analytics/controller/MlModelRegistryController.java`: 288 `parseUserId`
- `analytics/controller/MlSettingsController.java`: 108 `uuid`
- `analytics/controller/MlTrainingController.java`: 174 `parseUserId`
- `analytics/observability/AnalyticsOperationalMetrics.java`: 306 `count`, 328 `oldestPendingAgeSeconds`, 373 `average`
- `analytics/repository/DashboardAnalyticsRepository.java`: 166 `metadata`
- `analytics/service/AnalyticsAccessService.java`: 134 `parseUserId`
- `analytics/service/MlExternalImportParser.java`: 180 `toImportedRow`, 186 `toImportedRow`, 255 `toImportedRow`, 261 `toImportedRow`
- `analytics/service/MlImportSchema.java`: 23 `parseLabel`
- `analytics/vcl/CompilationBundle.java`: 208 `restore`
- `analytics/vcl/DurableSustained.java`: 314 `decode`
- `analytics/vcl/DurableWindowSession.java`: 284 `decode`
- `analytics/vcl/DurableZoneSession.java`: 327 `decode`
- `analytics/vcl/adapter/DurableJournalWindow.java`: 558 `recipe`
- `analytics/vcl/adapter/JdbcRuleDeployments.java`: 1038 `identity`, 1076 `read`
- `analytics/vcl/adapter/NativeDatasetSnapshots.java`: 171 `describe`
- `analytics/vcl/adapter/RuleStartCheckpointRecipe.java`: 112 `inputs`
- `analytics/vcl/adapter/WorkerDeploymentAdmission.java`: 150 `uuid`
- `analytics/vcl/adapter/WorkerRuleCompilationSnapshots.java`: 969 `uuid`

### common-business-contracts (1)

- `common/business/source/ConnectorProfile.java`: 199 `settings`

### common-security (1)

- `common/security/VclWorkerAssertion.java`: 219 `verify`

### common-vcl (9)

- `vcl/VclCircleRevision.java`: 103 `parse`
- `vcl/VclCoverageSearch.java`: 74 `parse`, 90 `parseResult`
- `vcl/VclObservationPage.java`: 228 `parse`
- `vcl/VclObservationRead.java`: 127 `parse`
- `vcl/VclObservationReadiness.java`: 124 `parsePin`, 176 `parse`
- `vcl/VclSourceCaptureDescription.java`: 48 `parse`
- `vcl/VclSourceCoverage.java`: 246 `parse`

### common-web (12)

- `common/web/AccountLifecycleOwnerClient.java`: 40 `accountLifecycle`
- `common/web/DatasetOwnerClient.java`: 106 `datasetRead`, 189 `workerDatasetRows`
- `common/web/ObservationOwnerClient.java`: 108 `internalObservationRead`
- `common/web/OwnerRevisionClient.java`: 57 `workerRevision`, 96 `read`
- `common/web/RuleAuthorityOwnerClient.java`: 100 `workerGrantDescription`, 130 `workerEvidencePolicy`, 184 `workerWindowAlert`
- `common/web/SourceCaptureOwnerClient.java`: 96 `workerSourceCapture`, 175 `workerSourcePost`, 241 `sourceObservationRead`

### dashboard-service (5)

- `dashboard/controller/DashboardCatalogController.java`: 262 `cursor`
- `dashboard/controller/DashboardQueryController.java`: 156 `decode`
- `dashboard/query/DashboardEvidenceExecution.java`: 233 `query`
- `dashboard/query/QueryTimeResolver.java`: 37 `resolve`
- `dashboard/query/WidgetQueryDecoder.java`: 308 `decode`

### device-service (16)

- `device/business/EnergyTariffPolicy.java`: 50 `save`
- `device/business/OperationalFacts.java`: 209 `schedule`
- `device/configurable/adapter/HttpNativeMigrationDependencies.java`: 103 `inspect`
- `device/configurable/adapter/NativeQuerySnapshots.java`: 239 `decode`
- `device/configurable/application/NativeImportWorker.java`: 34 `advanceConfirmedImports`, 43 `advanceConfirmedImports`, 53 `defer`
- `device/repository/DashboardScopeRepository.java`: 326 `interval`, 338 `tags`
- `device/security/AuthenticatedUserResolver.java`: 56 `fromBearerToken`
- `device/service/DeviceAnalyticsPolicyMapper.java`: 45 `fromJson`
- `device/service/DeviceDeletionCoordinator.java`: 107 `resume`
- `device/service/DeviceService.java`: 483 `toJson`
- `device/service/LocationService.java`: 202 `toTagsJson`
- `device/service/SensorService.java`: 157 `toJson`, 168 `fromJson`

### identity-service (1)

- `identity/security/JwtService.java`: 45 `parseAccessToken`

### ingestion-service (7)

- `ingestion/adapter/opcua/MiloOpcUaClientOperations.java`: 237 `close`, 242 `close`
- `ingestion/connector/ConnectorSupervisor.java`: 115 `dispatch`, 122 `dispatch`, 333 `releaseLease`
- `ingestion/connector/RedisConnectorLeaseManager.java`: 111 `parse`
- `ingestion/service/HorizontalScaleSmokeOperations.java`: 128 `ownsConnectorLease`

### simulator-service (5)

- `simulator/service/VehicleSimulationTarget.java`: 96 `require`
- `simulator/yaml/SimulationYamlValidator.java`: 65 `validate`, 170 `validateDurationRange`, 189 `validateDurationIfPresent`
- `simulator/yaml/VehicleGpsYamlValidation.java`: 172 `validate`

### telemetry-service (13)

- `telemetry/adapter/PositionSourceAccess.java`: 72 `requireFleet`, 115 `require`
- `telemetry/adapter/VariableSourceAccess.java`: 57 `require`, 84 `active`, 130 `activeBatch`
- `telemetry/observability/TelemetryOperationalMetrics.java`: 72 `count`, 96 `oldestPendingAgeSeconds`
- `telemetry/observation/ObservationCapture.java`: 82 `capture`, 105 `retry`, 200 `capture`
- `telemetry/observation/ObservationProjection.java`: 92 `validateSchema`, 308 `uuid`
- `telemetry/observation/ObservationSchemaConsumer.java`: 90 `consume`

## Empty catch blocks

Most carry a comment with the reason. Total: 25.

### ai-agent-service (12)

- `aiagent/conversation/ConversationStore.java`: 425
- `aiagent/orchestration/plan/IntentOrchestration.java`: 685
- `aiagent/orchestration/plan/IntentPreparationFailures.java`: 69
- `aiagent/orchestration/routing/BudgetedModelCalls.java`: 392
- `aiagent/service/AiAgentOrchestrator.java`: 415
- `aiagent/service/DeviceOutputNormalization.java`: 76
- `aiagent/trace/AssistantBoundaryObservationAspect.java`: 33, 41, 48, 53
- `aiagent/trace/AssistantTrace.java`: 170, 184

### alert-service (1)

- `alert/notification/provider/WebhookNotificationProviderAdapter.java`: 41

### analytics-service (2)

- `analytics/repository/DashboardAnalyticsRepository.java`: 142
- `analytics/vcl/adapter/JdbcKeyedTransactions.java`: 112

### common-web (1)

- `common/web/JdbcDeviceFence.java`: 37

### dashboard-service (1)

- `dashboard/query/DashboardEvidenceExecution.java`: 233

### device-service (4)

- `device/configurable/adapter/NativeImportReferences.java`: 99, 100
- `device/repository/DashboardScopeRepository.java`: 326
- `device/service/AccountProvisioning.java`: 61

### ingestion-service (3)

- `ingestion/adapter/opcua/MiloOpcUaClientOperations.java`: 237, 242
- `ingestion/connector/ConnectorSupervisor.java`: 333

### simulator-service (1)

- `simulator/runner/SimulationRunManager.java`: 519

## Nested ternary expressions

Total: 19.

### ai-agent-service (10)

- `aiagent/conversation/ConversationStore.java`: 100
- `aiagent/service/DashboardCapabilityContext.java`: 245
- `aiagent/service/DashboardOperationExpectations.java`: 47
- `aiagent/service/DashboardTaskConversation.java`: 215, 381
- `aiagent/service/DeviceSetupExecutor.java`: 50
- `aiagent/service/PlanClarifications.java`: 109, 117, 132, 370

### alert-service (1)

- `alert/repository/DashboardIncidentRepository.java`: 87

### analytics-service (4)

- `analytics/service/AnalyticsReadService.java`: 207
- `analytics/service/MlModelApprovalGateVerifier.java`: 115
- `analytics/service/MlTrainingWorker.java`: 542
- `analytics/vcl/adapter/JdbcKeyedTimers.java`: 223

### common-events (1)

- `common/events/telemetry/TelemetryFieldPolicy.java`: 137

### telemetry-service (3)

- `telemetry/observation/ObservationReads.java`: 88
- `telemetry/vehicle/ReviewedVehicleMonitoring.java`: 219
- `telemetry/vehicle/VehicleMonitoringRepository.java`: 67

## Maps kept in memory by a bean

Check that each one is bounded or cleaned. Total: 17.

### ai-agent-service (1)

- `aiagent/orchestration/contract/ProtocolValidator.java`:25

### alert-service (1)

- `alert/deduplication/AlertDeduplicationService.java`:28

### dashboard-service (1)

- `dashboard/query/CompactDashboardEvidence.java`:30

### ingestion-service (11)

- `ingestion/abuse/IngestionRateLimiter.java`:25
- `ingestion/adapter/opcua/OpcUaTelemetryAdapter.java`:41
- `ingestion/connector/ConnectorHealthManager.java`:14
- `ingestion/connector/ConnectorSupervisor.java`:36
- `ingestion/connector/ConnectorSupervisor.java`:37
- `ingestion/source/SourceProcessingProjection.java`:18
- `ingestion/source/SourceRegistryCache.java`:15
- `ingestion/source/SourceRegistryCache.java`:16
- `ingestion/source/SourceRegistryCache.java`:17
- `ingestion/source/SourceRuntimeConfigStore.java`:19
- `ingestion/source/SourceUsageRecorder.java`:15

### simulator-service (3)

- `simulator/generator/EnergyAccumulator.java`:11
- `simulator/generator/VehicleGpsGenerator.java`:25
- `simulator/runner/RunningSimulationRegistry.java`:14
