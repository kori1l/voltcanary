import { codeLabel } from "../../../shared/codeLabel";
import { CommandPhase, useEntityCommands } from "../../../components/useEntityCommands";
import type { DatasetWorkbenchModelFamily } from "../../ml-datasets/model/datasetWorkbench.types";
import type { MlDatasetSummary } from "../../../analytics/mlDatasetContract";
import { createTrainingRun, type MlTrainingRun } from "../../../analytics/mlTrainingApi";
import { MlModelFamily } from "../../../analytics/mlModelContract";
import type { MlFeatureSnapshotResponse } from "../../../analytics/mlFeatureSnapshotsApi";
import { MlLifecycleStatusFilter } from "../../../analytics/mlLifecycleContract";
import { Trans, useTranslation } from "react-i18next";
import { type FormEvent, useRef, useState } from "react";
import { safeMlError } from "../../../analytics/mlSettingsApi";
import { trainingBlockReason } from "../../../features/ml-settings/hooks/useTrainingDraft";
import { TrainingTemplate, trainingTemplates, humanizeAlgorithm } from "../model/trainingTemplates";
import { snapshotLabel } from "../model/mlConsolePresentation";
import type { MlArchiveOrDelete } from "../../../analytics/mlLifecycleActionContract";
import { useTrainingSelection } from "../hooks/useTrainingSelection";
import { FailurePredictionSettings } from "./FailurePredictionSettings";
import { MatchingTrainingRuns, type SubmittedTrainingRun } from "./MatchingTrainingRuns";
import { TrainingRunList } from "./TrainingRunList";
import type { PipelineContext } from "../model/pipelineContext";
import { markWorkflowDraftSaved, useWorkflowDraft } from "../../../components/workflowDraftContext";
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
  onLifecycle: (run: MlTrainingRun, action: MlArchiveOrDelete) => Promise<void>;
  setError: (value: string | null) => void;
}) {
  const { t } = useTranslation();
  const submitted = useRef<SubmittedTrainingRun | null>(null);
  const pending = useRef(false);
  const commands = useEntityCommands();
  const [savedRuns, setSavedRuns] = useState<Record<string, MlTrainingRun>>({});
  const keepSavedRun = (run: MlTrainingRun) =>
    setSavedRuns((current) => ({ ...current, [run.id]: run }));
  const [queueing, setQueueing] = useState(false);
  const {
    draft,
    setDraft,
    clearDraft,
    recovered,
    readyDatasets,
    selectedDataset,
    availableSnapshots,
    compatibleSnapshots,
    selectedSnapshot,
    editingFailureHorizon,
  } = useTrainingSelection({
    accountId: props.accountId,
    datasets: props.datasets,
    featureSnapshots: props.featureSnapshots,
    pipeline: props.pipelineContext,
  });
  useWorkflowDraft(recovered, clearDraft);
  const { datasetVersionId, featureSnapshotId, modelFamily, algorithm, failureHorizonDays } = draft;
  const selectedTemplate = trainingTemplates[modelFamily];
  const trainingDisabledReason = trainingBlockReason(
    datasetVersionId,
    featureSnapshotId,
    selectedSnapshot,
    modelFamily,
    failureHorizonDays,
  );

  function chooseTemplate(nextModelFamily: DatasetWorkbenchModelFamily) {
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
              modelFamily === MlModelFamily.FAILURE_PREDICTION ? draft.minimumPositiveLabels : null,
            minimumLabelCoverage:
              modelFamily === MlModelFamily.FAILURE_PREDICTION ? draft.minimumLabelCoverage : null,
            hyperparametersJson: "{}",
          }),
        onCommitted: (createdRun) => {
          props.onConfirmed?.();
          keepSavedRun(createdRun);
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
      {commands.outcomes["training:create"]?.phase === CommandPhase.UNKNOWN_RESULT ? (
        <MatchingTrainingRuns
          runs={props.runs}
          submitted={submitted.current}
          onSelect={(run) => {
            commands.reconcile("training:create", run);
            props.onPipelineChange?.({ runId: run.id });
            clearDraft();
          }}
        />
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
              {codeLabel(selectedDataset.sourceType)} / {codeLabel(selectedDataset.splitStrategy)} /{" "}
              {selectedDataset.immutableRowReference
                ? t("features.immutableRowsReady")
                : t("features.artifactBacked")}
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
          <FailurePredictionSettings
            draft={draft}
            setDraft={setDraft}
            snapshot={selectedSnapshot}
            onEditingHorizon={(editing) => {
              editingFailureHorizon.current = editing;
            }}
            onHorizonConfirmed={(horizonDays) => props.onPipelineChange?.({ horizonDays })}
          />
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
      <TrainingRunList
        runs={props.runs}
        savedRuns={savedRuns}
        commands={commands}
        available={props.runsAvailable}
        page={props.page}
        hasMore={props.hasMore}
        loading={props.loading}
        onPageChange={props.onPageChange}
        statusFilter={props.statusFilter}
        onFilterChange={props.onFilterChange}
        isLifecyclePending={props.isLifecyclePending}
        onLifecycle={props.onLifecycle}
        onSaved={(run) => {
          props.onConfirmed?.();
          keepSavedRun(run);
        }}
        onChanged={props.onChanged}
      />
    </div>
  );
}
