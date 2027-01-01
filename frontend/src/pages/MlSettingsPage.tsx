import { CommandPhase } from "../components/useEntityCommands";
import { useEffect, useEffectEvent, useState } from "react";
import { Trans, useTranslation } from "react-i18next";
import { useTaskEvidence } from "../aiAgent/taskEvidence";
import { MlLifecycleStatusFilter } from "../analytics/mlLifecycleContract";
import { MlModelFamily } from "../analytics/mlModelContract";
import { ConsoleRouteContext, useConsoleQuery } from "../app/useConsoleQuery";
import { CommandFeedback } from "../components/CommandFeedback";
import { ReadRefresh } from "../components/ReadRefresh";
import { ResourceErrors } from "../components/ResourceErrors";
import { SectionFeedback } from "../components/SectionFeedback";
import { useActionConfirmation } from "../components/useActionConfirmation";
import { MlDatasetsPanel } from "../features/ml-settings/components/MlDatasetsPanel";
import { MlImportTab } from "../features/ml-settings/components/MlImportTab";
import { MlLabelsPanel } from "../features/ml-settings/components/MlLabelsPanel";
import { MlModelsPanel } from "../features/ml-settings/components/MlModelsPanel";
import { MlMonitoringTab } from "../features/ml-settings/components/MlMonitoringTab";
import { WorkflowPipelineRail } from "../features/ml-settings/components/MlPipelineRail";
import { MlPoliciesPanel } from "../features/ml-settings/components/MlPoliciesPanel";
import { SettingsTab } from "../features/ml-settings/components/MlSettingsTab";
import { MlTrainingPanel } from "../features/ml-settings/components/MlTrainingPanel";
import {
  MlSection,
  MlSectionPicker,
  MlWorkspaceSections,
} from "../features/ml-settings/components/MlWorkspaceSections";
import { PipelineContextSelection } from "../features/ml-settings/components/PipelineContextSelection";
import { useMlLifecycleCommands } from "../features/ml-settings/hooks/useMlLifecycleCommands";
import { useMlPipeline } from "../features/ml-settings/hooks/useMlPipeline";
import { useMlPipelineSelection } from "../features/ml-settings/hooks/useMlPipelineSelection";
import { useMlWorkspaceData } from "../features/ml-settings/hooks/useMlWorkspaceData";

/** The section where the user completes each pipeline step. */
const pipelineStepSections: Record<string, MlSection> = {
  dataset: MlSection.DATASETS,
  labels: MlSection.LABELS,
  snapshot: MlSection.DATASETS,
  training: MlSection.TRAINING,
  model: MlSection.MODELS,
  policy: MlSection.POLICIES,
  monitoring: MlSection.MONITORING,
};

export function MlSettingsPage() {
  useTranslation();
  return (
    <ConsoleRouteContext fallbackPath="/settings/ml">
      <MlSettingsScreen />
    </ConsoleRouteContext>
  );
}
function MlSettingsScreen() {
  const { t } = useTranslation();
  const query = useConsoleQuery();
  const confirmation = useActionConfirmation();
  const [activeTab, setActiveTab] = query.state<MlSection>("tab", MlSection.SETTINGS);
  const selection = useMlPipelineSelection(query);
  const workflowMode = selection.family;
  const [datasetStatusFilter, setDatasetStatusFilter] = useState<MlLifecycleStatusFilter>(
    MlLifecycleStatusFilter.DEFAULT,
  );
  const [trainingStatusFilter, setTrainingStatusFilter] = useState<MlLifecycleStatusFilter>(
    MlLifecycleStatusFilter.DEFAULT,
  );
  const [modelStatusFilter, setModelStatusFilter] = useState<MlLifecycleStatusFilter>(
    MlLifecycleStatusFilter.DEFAULT,
  );
  const [policyStatusFilter, setPolicyStatusFilter] = useState<MlLifecycleStatusFilter>(
    MlLifecycleStatusFilter.DEFAULT,
  );
  const workspace = useMlWorkspaceData({
    datasetStatusFilter,
    trainingStatusFilter,
    selectedTrainingRunId: selection.context.runId,
    selectedDatasetVersionId: selection.context.datasetVersionId,
    modelStatusFilter,
    policyStatusFilter,
  });
  const {
    values,
    effective,
    deviceId,
    setDeviceId,
    deviceMode,
    prediction,
    statusError,
    error,
    setError,
    message,
    setMessage,
    busy,
    datasets,
    trainingRuns,
    models,
    policies,
    devices,
    featureSnapshots,
    loadAccount: loadAccountSettings,
    loadDevice: loadDeviceSettings,
    refreshMlWorkspace,
    save,
    clearOverride,
    refreshLabels,
    set,
  } = workspace;
  const lifecycle = useMlLifecycleCommands(
    confirmation.confirm,
    refreshMlWorkspace,
    setError,
    setMessage,
  );
  const pipeline = useMlPipeline(selection, workspace);
  const selectedDataset = datasets.find(
    (dataset) => dataset.datasetVersionId === pipeline.context.datasetVersionId,
  );
  useTaskEvidence({
    names: {
      dataset: selectedDataset?.name,
      device: devices.find((device) => device.id === pipeline.context.deviceId)?.name,
    },
    interval: selectedDataset
      ? { from: selectedDataset.sourceWindowStart, to: selectedDataset.sourceWindowEnd }
      : undefined,
  });
  async function loadAccount() {
    if (query.params.get("scope") !== "device") await loadAccountSettings();
    else query.update({ scope: "account", deviceId: null });
  }
  async function loadDevice() {
    if (!deviceId.trim()) {
      setError(t("pages.deviceIdIsRequired"));
      return;
    }
    if (query.params.get("scope") === "device" && query.params.get("deviceId") === deviceId.trim())
      await loadDeviceSettings(deviceId);
    else query.update({ scope: "device", deviceId: deviceId.trim() });
  }
  const settingsDeviceId =
    query.params.get("scope") === "device" ? query.params.get("deviceId") : null;
  const openSettingsScope = useEffectEvent((selected: string | null) => {
    if (selected) {
      setDeviceId(selected);
      void loadDeviceSettings(selected);
    } else void loadAccountSettings();
  });
  useEffect(() => openSettingsScope(settingsDeviceId), [settingsDeviceId]);

  return (
    <>
      <header className="page-header">
        <h1>{t("app.mlWorkspace")}</h1>
        <p>{t("pages.predictionPolicyTrainingAssetsDeploymentAndReadOnlyModelReadiness")}</p>
      </header>
      <MlSectionPicker value={activeTab} onChange={setActiveTab} />
      {confirmation.dialog}
      <CommandFeedback outcomes={lifecycle.outcomes} onRetryRead={lifecycle.retryRead} />
      {lifecycle.outcomes["snapshot:generate"]?.phase === CommandPhase.UNKNOWN_RESULT &&
      pipeline.context.snapshotId ? (
        <button
          type="button"
          className="ghost-button"
          onClick={() => {
            const record = featureSnapshots.find(
              (snapshot) => snapshot.id === pipeline.context.snapshotId,
            );
            if (record) lifecycle.reconcile("snapshot:generate", record);
          }}
        >
          <Trans
            i18nKey="pages.confirmReviewedSnapshot2"
            values={{ value0: pipeline.context.snapshotId }}
          />
        </button>
      ) : null}
      <ReadRefresh
        scope={JSON.stringify([
          datasetStatusFilter,
          trainingStatusFilter,
          modelStatusFilter,
          policyStatusFilter,
        ])}
        refresh={refreshMlWorkspace}
      />
      {message && (
        <div className="success-message" role="status">
          {message}
        </div>
      )}
      {error && (
        <div className="error-message" role="alert">
          {error}
        </div>
      )}
      <ResourceErrors sections={[...workspace.sections, ...workspace.selectorSections]} />
      <PipelineContextSelection
        context={pipeline.context}
        evidence={pipeline.evidence}
        onChange={pipeline.select}
      />
      {pipeline.context.family === MlModelFamily.FAILURE_PREDICTION &&
      pipeline.context.datasetVersionId ? (
        <SectionFeedback
          resource={workspace.labelResource}
          label={t("pages.selectedDatasetLabels")}
          onRetry={() => void refreshLabels(pipeline.context.datasetVersionId)}
        />
      ) : null}
      <WorkflowPipelineRail
        mode={workflowMode}
        onModeChange={pipeline.setFamily}
        steps={pipeline.steps}
        onStep={(id) => setActiveTab(pipelineStepSections[id] ?? MlSection.DATASETS)}
      />
      <MlWorkspaceSections value={activeTab} onChange={setActiveTab}>
        {activeTab === MlSection.SETTINGS && (
          <SettingsTab
            busy={busy}
            clearOverride={clearOverride}
            deviceId={deviceId}
            deviceMode={deviceMode}
            devices={devices}
            effective={effective}
            loadAccount={loadAccount}
            loadDevice={loadDevice}
            prediction={prediction}
            save={save}
            setDeviceId={setDeviceId}
            setValue={set}
            statusError={statusError}
            values={values}
          />
        )}
        {activeTab === MlSection.DATASETS && (
          <MlDatasetsPanel
            workspace={workspace}
            lifecycle={lifecycle}
            pipeline={pipeline}
            statusFilter={datasetStatusFilter}
            onFilterChange={setDatasetStatusFilter}
          />
        )}
        {activeTab === MlSection.IMPORT && (
          <MlImportTab
            existingDatasets={datasets}
            refreshRecords={refreshMlWorkspace}
            onImported={async (summary) => {
              setMessage(summary);
              if (!(await refreshMlWorkspace()))
                throw new Error(t("pages.importCommittedWorkspaceReadsAreUnavailable"));
            }}
            setError={setError}
          />
        )}
        {activeTab === MlSection.LABELS && (
          <MlLabelsPanel workspace={workspace} lifecycle={lifecycle} pipeline={pipeline} />
        )}
        {activeTab === MlSection.TRAINING && (
          <MlTrainingPanel
            workspace={workspace}
            lifecycle={lifecycle}
            pipeline={pipeline}
            statusFilter={trainingStatusFilter}
            onFilterChange={setTrainingStatusFilter}
          />
        )}
        {activeTab === MlSection.MODELS && (
          <MlModelsPanel
            workspace={workspace}
            lifecycle={lifecycle}
            pipeline={pipeline}
            statusFilter={modelStatusFilter}
            onFilterChange={setModelStatusFilter}
          />
        )}
        {activeTab === MlSection.POLICIES && (
          <MlPoliciesPanel
            workspace={workspace}
            lifecycle={lifecycle}
            pipeline={pipeline}
            statusFilter={policyStatusFilter}
            onFilterChange={setPolicyStatusFilter}
          />
        )}
        {activeTab === MlSection.MONITORING && (
          <MlMonitoringTab
            dataAvailable={workspace.dataAvailable}
            datasets={datasets}
            deviceId={deviceId}
            models={models}
            policies={policies}
            prediction={prediction}
            statusError={statusError}
            trainingRuns={trainingRuns}
          />
        )}
      </MlWorkspaceSections>
    </>
  );
}
