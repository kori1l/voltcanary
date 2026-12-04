import { isOneOf } from "../../../shared/valueMembership";
import { MlDatasetStatus } from "../../../analytics/mlModuleApi";
import { MlTrainingRunStatus } from "../../../analytics/mlModuleApi";
import { MlModelFamily } from "../../../analytics/mlModuleApi";
import { Trans, useTranslation } from "react-i18next";
import { PageNavigation } from "../../../components/PageNavigation";
import { trainingPageSize } from "../../../analytics/mlModuleApi";
import { FormEvent, useEffect, useRef, useState } from "react";
import {
  cancelTrainingRun,
  createTrainingRun,
  MlDatasetSummary,
  MlFeatureSnapshotResponse,
  MlLifecycleStatusFilter,
  MlTrainingRun,
  retryTrainingRun,
} from "../../../analytics/mlModuleApi";
import { safeMlError } from "../../../analytics/mlSettingsApi";
import {
  trainingBlockReason,
  useTrainingDraft,
} from "../../../features/ml-settings/hooks/useTrainingDraft";
import {
  ArchiveDeleteAction,
  TrainingTemplate,
  trainingTemplates,
  humanizeAlgorithm,
  snapshotLabel,
} from "../model/mlConsolePresentation";
import { StatusFilterSelect } from "./MlLifecycleFilter";
import type { PipelineContext } from "../model/pipelineContext";
import { markWorkflowDraftSaved, useWorkflowDraft } from "../../../components/workflowDraftContext";
import { useEntityCommands } from "../../../components/useEntityCommands";
import { CommandFeedback } from "../../../components/CommandFeedback";

export function TrainingTab(props: {
  pipelineContext?: PipelineContext;
  onPipelineChange?: (value: Partial<PipelineContext>) => void;
  accountId: string;
  datasets: MlDatasetSummary[];
  featureSnapshots: MlFeatureSnapshotResponse[];
  runs: MlTrainingRun[];
  page?: number;
  hasMore?: boolean;
  loading?: boolean;
  onPageChange?: (page: number) => void;
  runsAvailable?: boolean;
  statusFilter: MlLifecycleStatusFilter;
  onChanged: () => Promise<void>;
  onConfirmed?: () => void;
  onFilterChange: (value: MlLifecycleStatusFilter) => Promise<void>;
  isLifecyclePending?: (id: string, action: string) => boolean;
  onLifecycle: (run: MlTrainingRun, action: ArchiveDeleteAction) => Promise<void>;
  setError: (value: string | null) => void;
}) {
  const { t } = useTranslation();
  const submitted = useRef<{
    dataset: string;
    snapshot: string;
    family: string;
    algorithm: string;
    ids: Set<string>;
  } | null>(null);
  const pending = useRef(false);
  const editingFailureHorizon = useRef(false);
  const commands = useEntityCommands();
  const [savedRuns, setSavedRuns] = useState<Record<string, MlTrainingRun>>({});
  const [queueing, setQueueing] = useState(false);
  const readyDatasets = props.datasets.filter(
    (dataset) => dataset.status === MlDatasetStatus.READY,
  );
  const [draft, setDraft, clearDraft, recovered] = useTrainingDraft(
    props.accountId,
    props.pipelineContext?.datasetVersionId || "new",
    props.pipelineContext,
  );
  useWorkflowDraft(recovered, clearDraft);
  const {
    datasetVersionId,
    featureSnapshotId,
    modelFamily,
    algorithm,
    failureHorizonDays,
    minimumPositiveLabels,
    minimumLabelCoverage,
  } = draft;
  const selectedTemplate = trainingTemplates[modelFamily];
  const selectedDataset = readyDatasets.find(
    (dataset) => dataset.datasetVersionId === datasetVersionId,
  );
  const availableSnapshots = props.featureSnapshots.filter(
    (snapshot) => snapshot.datasetVersionId === datasetVersionId,
  );
  const compatibleSnapshots = availableSnapshots.filter(
    (snapshot) => (snapshot.modelFamily ?? MlModelFamily.ANOMALY_DETECTION) === modelFamily,
  );
  const selectedSnapshot = availableSnapshots.find((snapshot) => snapshot.id === featureSnapshotId);
  const trainingDisabledReason = trainingBlockReason(
    datasetVersionId,
    featureSnapshotId,
    selectedSnapshot,
    modelFamily,
    failureHorizonDays,
  );

  useEffect(() => {
    if (!props.pipelineContext && !datasetVersionId && readyDatasets[0]) {
      setDraft((current) => ({ ...current, datasetVersionId: readyDatasets[0].datasetVersionId }));
    }
  }, [datasetVersionId, readyDatasets, setDraft]);
  useEffect(() => {
    if (props.pipelineContext)
      setDraft((previous) => ({
        ...previous,
        datasetVersionId: props.pipelineContext!.datasetVersionId,
        featureSnapshotId: props.pipelineContext!.snapshotId,
        modelFamily: props.pipelineContext!.family,
        failureHorizonDays: editingFailureHorizon.current
          ? previous.failureHorizonDays
          : (props.pipelineContext!.horizonDays ?? previous.failureHorizonDays),
      }));
  }, [
    props.pipelineContext?.datasetVersionId,
    props.pipelineContext?.snapshotId,
    props.pipelineContext?.family,
    props.pipelineContext?.horizonDays,
  ]);

  useEffect(() => {
    if (
      datasetVersionId &&
      featureSnapshotId &&
      !availableSnapshots.some((snapshot) => snapshot.id === featureSnapshotId)
    ) {
      setDraft((current) => ({ ...current, featureSnapshotId: "" }));
    }
  }, [availableSnapshots, datasetVersionId, featureSnapshotId, setDraft]);

  useEffect(() => {
    if (
      !props.pipelineContext &&
      datasetVersionId &&
      !featureSnapshotId &&
      compatibleSnapshots[0]
    ) {
      setDraft((current) => ({
        ...current,
        featureSnapshotId: compatibleSnapshots[0].id,
        failureHorizonDays:
          modelFamily === MlModelFamily.FAILURE_PREDICTION
            ? (compatibleSnapshots[0].horizonDays ?? current.failureHorizonDays)
            : current.failureHorizonDays,
      }));
    }
  }, [compatibleSnapshots, datasetVersionId, featureSnapshotId, modelFamily, setDraft]);

  function chooseTemplate(nextModelFamily: "ANOMALY_DETECTION" | "FAILURE_PREDICTION") {
    const nextSnapshot = availableSnapshots.find(
      (snapshot) => (snapshot.modelFamily ?? MlModelFamily.ANOMALY_DETECTION) === nextModelFamily,
    );
    props.onPipelineChange?.({
      family: nextModelFamily,
      snapshotId: nextSnapshot?.id ?? "",
      horizonDays:
        nextModelFamily === MlModelFamily.FAILURE_PREDICTION
          ? (nextSnapshot?.horizonDays ?? failureHorizonDays)
          : null,
      runId: "",
      modelId: "",
      policyId: "",
    });
    setDraft((current) => ({
      ...current,
      modelFamily: nextModelFamily,
      featureSnapshotId: nextSnapshot?.id ?? "",
      algorithm: trainingTemplates[nextModelFamily].defaultAlgorithm,
      failureHorizonDays:
        nextModelFamily === MlModelFamily.FAILURE_PREDICTION
          ? (nextSnapshot?.horizonDays ?? current.failureHorizonDays)
          : current.failureHorizonDays,
    }));
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (pending.current || commands.isBlocked("training:create")) return;
    if (trainingDisabledReason) {
      props.setError(trainingDisabledReason);
      return;
    }
    if (selectedSnapshot?.modelFamily && selectedSnapshot.modelFamily !== modelFamily) {
      props.setError(
        t("features.featureSnapshotFamilyValueMustMatchTrainingFamilyValue", {
          value0: selectedSnapshot.modelFamily,
          value1: modelFamily,
        }),
      );
      return;
    }
    if (
      modelFamily === MlModelFamily.FAILURE_PREDICTION &&
      (!failureHorizonDays || failureHorizonDays < 1)
    ) {
      props.setError(t("features.failurePredictionRequiresAPositiveHorizon"));
      return;
    }
    if (
      modelFamily === MlModelFamily.FAILURE_PREDICTION &&
      selectedSnapshot?.horizonDays &&
      selectedSnapshot.horizonDays !== failureHorizonDays
    ) {
      props.setError(
        t("features.featureSnapshotHorizonValueMustMatchTrainingHorizonValue", {
          value0: selectedSnapshot.horizonDays,
          value1: failureHorizonDays,
        }),
      );
      return;
    }
    submitted.current = {
      dataset: datasetVersionId,
      snapshot: featureSnapshotId,
      family: modelFamily,
      algorithm,
      ids: new Set(props.runs.map((run) => run.id)),
    };
    pending.current = true;
    setQueueing(true);
    try {
      await commands.run("training:create", {
        label: t("features.queueTraining"),
        nonIdempotent: true,
        mutate: () =>
          createTrainingRun({
            datasetVersionId,
            featureSnapshotId: featureSnapshotId || null,
            modelFamily,
            algorithm,
            failureHorizonDays:
              modelFamily === MlModelFamily.FAILURE_PREDICTION ? failureHorizonDays : null,
            minimumPositiveLabels:
              modelFamily === MlModelFamily.FAILURE_PREDICTION ? minimumPositiveLabels : null,
            minimumLabelCoverage:
              modelFamily === MlModelFamily.FAILURE_PREDICTION ? minimumLabelCoverage : null,
            hyperparametersJson: "{}",
          }),
        onCommitted: (createdRun) => {
          props.onConfirmed?.();
          setSavedRuns((current) => ({ ...current, [createdRun.id]: createdRun }));
          props.onPipelineChange?.({ runId: createdRun.id, modelId: "", policyId: "" });
          clearDraft();
          markWorkflowDraftSaved("ml-training");
        },
        refresh: props.onChanged,
      });
    } catch (error) {
      props.setError(safeMlError(error));
    } finally {
      pending.current = false;
      setQueueing(false);
    }
  }

  return (
    <div className="ml-workflow-grid">
      <CommandFeedback outcomes={commands.outcomes} onRetryRead={commands.retryRead} />
      {commands.outcomes["training:create"]?.phase === "unknown-result" ? (
        <div>
          <p>{t("features.reviewExistingTrainingRunsBeforeQueueingAnotherMatchingLineageDoes")}</p>
          {props.runs
            .filter(
              (run) =>
                submitted.current &&
                !submitted.current.ids.has(run.id) &&
                run.datasetVersionId === submitted.current.dataset &&
                (run.featureSnapshotId ?? "") === submitted.current.snapshot &&
                run.modelFamily === submitted.current.family &&
                run.algorithm === submitted.current.algorithm,
            )
            .map((run) => (
              <button
                type="button"
                key={run.id}
                onClick={() => {
                  commands.reconcile("training:create", run);
                  props.onPipelineChange?.({ runId: run.id });
                  clearDraft();
                }}
              >
                <Trans
                  i18nKey="features.useMatchingTrainingRun2"
                  values={{ value0: run.id, value1: run.status }}
                />
              </button>
            ))}
        </div>
      ) : null}
      <form className="panel ml-workflow-form" data-draft-id="ml-training" onSubmit={submit}>
        <div className="section-header">
          <div>
            <h2>{t("features.createTrainingRun")}</h2>
            <p>{t("features.chooseATemplateConfirmTheDataPrerequisitesThenQueueA")}</p>
          </div>
          <span className="status-badge">{selectedTemplate.badge}</span>
        </div>
        <div className="ml-template-grid" role="group" aria-label={t("features.trainingTemplate")}>
          {(Object.values(trainingTemplates) as TrainingTemplate[]).map((template) => (
            <button
              className={`ml-template-option ${modelFamily === template.modelFamily ? "ml-template-option-active" : ""}`}
              key={template.modelFamily}
              onClick={() => chooseTemplate(template.modelFamily)}
              type="button"
            >
              <strong>{template.title}</strong>
              <span>{template.description}</span>
            </button>
          ))}
        </div>
        <section className="ml-inline-panel">
          <h3>
            <Trans i18nKey="features.checklist2" values={{ value0: selectedTemplate.title }} />
          </h3>
          <ul className="ml-checklist">
            {selectedTemplate.checklist.map((item) => (
              <li key={item}>{item}</li>
            ))}
          </ul>
        </section>
        <div className="ml-control-grid">
          <label>
            {t("features.datasetVersion")}{" "}
            <select
              value={datasetVersionId}
              onChange={(e) => {
                setDraft((current) => ({
                  ...current,
                  datasetVersionId: e.target.value,
                  featureSnapshotId: "",
                }));
                props.onPipelineChange?.({
                  datasetVersionId: e.target.value,
                  snapshotId: "",
                  runId: "",
                  modelId: "",
                  policyId: "",
                });
              }}
            >
              <option value="">{t("features.selectDatasetVersion")}</option>
              {readyDatasets.map((dataset) => (
                <option key={dataset.datasetVersionId} value={dataset.datasetVersionId}>
                  <Trans
                    i18nKey="features.v7"
                    values={{ value0: dataset.name, value1: dataset.version }}
                  />
                </option>
              ))}
            </select>
          </label>
          <label>
            {t("features.featureSnapshot")}{" "}
            <select
              value={featureSnapshotId}
              onChange={(e) => {
                const snapshotId = e.target.value;
                const snapshot = availableSnapshots.find((item) => item.id === snapshotId);
                const horizonDays =
                  modelFamily === MlModelFamily.FAILURE_PREDICTION
                    ? (snapshot?.horizonDays ?? failureHorizonDays)
                    : null;
                setDraft((current) => ({
                  ...current,
                  featureSnapshotId: snapshotId,
                  failureHorizonDays: horizonDays ?? current.failureHorizonDays,
                }));
                props.onPipelineChange?.({
                  snapshotId,
                  horizonDays,
                  runId: "",
                  modelId: "",
                  policyId: "",
                });
              }}
            >
              <option value="">{t("features.noSnapshotSelected")}</option>
              {availableSnapshots.map((snapshot) => (
                <option key={snapshot.id} value={snapshot.id}>
                  {snapshotLabel(snapshot)}
                </option>
              ))}
            </select>
          </label>
          <label>
            {t("features.algorithm")}{" "}
            <select
              value={algorithm}
              onChange={(e) => setDraft((current) => ({ ...current, algorithm: e.target.value }))}
            >
              {selectedTemplate.algorithms.map((value) => (
                <option key={value} value={value}>
                  {humanizeAlgorithm(value)}
                </option>
              ))}
            </select>
          </label>
        </div>
        {selectedDataset && (
          <div className="ml-readout">
            <strong>
              <Trans
                i18nKey="features.v7"
                values={{ value0: selectedDataset.name, value1: selectedDataset.version }}
              />
            </strong>
            <span>
              {selectedDataset.sourceType} / {selectedDataset.splitStrategy} /{" "}
              {selectedDataset.immutableRowReference ? "immutable rows ready" : "artifact-backed"}
            </span>
          </div>
        )}
        {compatibleSnapshots.length > 0 && (
          <div className="ml-readout">
            <strong>
              <Trans
                i18nKey="features.compatibleFeatureSnapshots2"
                values={{ value0: compatibleSnapshots.length }}
              />
            </strong>
            <span>{compatibleSnapshots.map(snapshotLabel).join(" | ")}</span>
          </div>
        )}
        {modelFamily === MlModelFamily.FAILURE_PREDICTION && (
          <section className="ml-inline-panel">
            <h3>{t("features.failurePredictionGates")}</h3>
            <div className="ml-form-grid">
              <label>
                {t("features.predictionHorizon")}{" "}
                <input
                  min="1"
                  max="365"
                  type="number"
                  value={failureHorizonDays || ""}
                  onFocus={() => {
                    editingFailureHorizon.current = true;
                  }}
                  onChange={(event) => {
                    const value = Number(event.currentTarget.value);
                    setDraft((current) => ({ ...current, failureHorizonDays: value }));
                  }}
                  onBlur={() => {
                    editingFailureHorizon.current = false;
                    if (failureHorizonDays > 0 && failureHorizonDays <= 365)
                      props.onPipelineChange?.({ horizonDays: failureHorizonDays });
                  }}
                />
              </label>
              <label>
                {t("features.minimumPositiveLabels")}{" "}
                <input
                  min="1"
                  type="number"
                  value={minimumPositiveLabels}
                  onChange={(event) => {
                    const value = Number(event.currentTarget.value);
                    setDraft((current) => ({ ...current, minimumPositiveLabels: value }));
                  }}
                />
              </label>
              <label>
                {t("features.minimumLabelCoverage")}{" "}
                <input
                  max="1"
                  min="0"
                  step="0.01"
                  type="number"
                  value={minimumLabelCoverage}
                  onChange={(event) => {
                    const value = Number(event.currentTarget.value);
                    setDraft((current) => ({ ...current, minimumLabelCoverage: value }));
                  }}
                />
              </label>
            </div>
            {selectedSnapshot?.horizonDays &&
              selectedSnapshot.horizonDays !== failureHorizonDays && (
                <div className="warning-message">
                  {t("features.featureSnapshotHorizon")} {selectedSnapshot.horizonDays}{" "}
                  {t("features.differsFromTrainingHorizon")} {failureHorizonDays}.
                </div>
              )}
            {selectedSnapshot?.modelFamily && selectedSnapshot.modelFamily !== modelFamily && (
              <div className="warning-message">
                {t("features.featureSnapshotFamily")} {selectedSnapshot.modelFamily}{" "}
                {t("features.differsFromTrainingFamily")} {modelFamily}.
              </div>
            )}
            <div className="ml-readout">
              <strong>{t("features.beforeQueueing")}</strong>
              <span>
                <Trans
                  i18nKey="features.generateHorizonLabelsForDaysThenBuildAFailure"
                  values={{ value0: failureHorizonDays }}
                />
              </span>
            </div>
          </section>
        )}
        {trainingDisabledReason && <div className="warning-message">{trainingDisabledReason}</div>}
        <button
          className="primary-button"
          disabled={
            queueing || commands.isBlocked("training:create") || Boolean(trainingDisabledReason)
          }
          title={trainingDisabledReason ?? undefined}
        >
          {queueing ? t("features.queueing") : t("features.queueTraining")}
        </button>
      </form>
      <section className="panel">
        <div className="section-header">
          <div>
            <h2>{t("features.trainingRuns")}</h2>
          </div>
          <StatusFilterSelect
            label={t("features.trainingStatusFilter")}
            value={props.statusFilter}
            onChange={props.onFilterChange}
          />
        </div>
        {props.onPageChange ? (
          <PageNavigation
            offset={(props.page ?? 0) * trainingPageSize}
            size={trainingPageSize}
            hasMore={props.hasMore ?? false}
            loading={props.loading ?? false}
            loaded={props.runs.length}
            onChange={(offset) => props.onPageChange?.(offset / trainingPageSize)}
          />
        ) : null}
        {props.runsAvailable === false ? (
          <p>{t("features.trainingRecordsUnavailableOrLoading")}</p>
        ) : props.runs.length === 0 ? (
          <div className="empty-state">{t("features.noTrainingRunsYet")}</div>
        ) : (
          props.runs.map((record) => {
            const run = savedRuns[record.id] ?? record;
            return (
              <div className="ml-readout" key={run.id}>
                <strong>
                  {run.modelFamily} / {run.algorithm}
                </strong>
                <span>
                  {run.status} /{" "}
                  {run.logSummary ?? run.failureReason ?? t("features.waitingForWorker")}
                </span>
                <div className="action-row action-row-start">
                  {isOneOf(run.status, [
                    MlTrainingRunStatus.QUEUED,
                    MlTrainingRunStatus.RUNNING,
                  ]) && (
                    <button
                      aria-label={t("features.cancelTrainingRunValue", { value0: run.id })}
                      className="ghost-button"
                      disabled={commands.isPending(`run:${run.id}:cancel`)}
                      onClick={() =>
                        void commands.run(`run:${run.id}:cancel`, {
                          label: t("features.cancelTraining"),
                          mutate: () => cancelTrainingRun(run.id),
                          onCommitted: (saved) => {
                            props.onConfirmed?.();
                            setSavedRuns((current) => ({ ...current, [saved.id]: saved }));
                          },
                          refresh: props.onChanged,
                        })
                      }
                      type="button"
                    >
                      {t("components.cancel")}
                    </button>
                  )}
                  {isOneOf(run.status, [
                    MlTrainingRunStatus.FAILED,
                    MlTrainingRunStatus.CANCELED,
                  ]) && (
                    <button
                      aria-label={t("features.retryTrainingRunValue", { value0: run.id })}
                      className="ghost-button"
                      disabled={commands.isPending(`run:${run.id}:retry`)}
                      onClick={() =>
                        void commands.run(`run:${run.id}:retry`, {
                          label: t("features.retryTraining"),
                          mutate: () => retryTrainingRun(run.id),
                          onCommitted: (saved) => {
                            props.onConfirmed?.();
                            setSavedRuns((current) => ({ ...current, [saved.id]: saved }));
                          },
                          refresh: props.onChanged,
                        })
                      }
                      type="button"
                    >
                      {t("components.retry")}
                    </button>
                  )}
                  {isOneOf(run.status, [
                    MlTrainingRunStatus.SUCCEEDED,
                    MlTrainingRunStatus.FAILED,
                    MlTrainingRunStatus.CANCELED,
                  ]) && (
                    <button
                      aria-label={t("features.archiveTrainingRunValue", { value0: run.id })}
                      className="ghost-button"
                      disabled={props.isLifecyclePending?.(run.id, "archive")}
                      onClick={() => void props.onLifecycle(run, "archive")}
                      type="button"
                    >
                      {t("features.archive")}
                    </button>
                  )}
                  {isOneOf(run.status, [
                    MlTrainingRunStatus.FAILED,
                    MlTrainingRunStatus.CANCELED,
                  ]) && (
                    <button
                      aria-label={t("features.deleteTrainingRunValue", { value0: run.id })}
                      className="ghost-button"
                      disabled={props.isLifecyclePending?.(run.id, "delete")}
                      onClick={() => void props.onLifecycle(run, "delete")}
                      type="button"
                    >
                      {t("devices.delete")}
                    </button>
                  )}
                </div>
              </div>
            );
          })
        )}
      </section>
    </div>
  );
}
