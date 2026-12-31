import { ResourceStatus } from "../../../components/useSectionResource";
import { isOneOf } from "../../../shared/valueMembership";
import { useEffect, useEffectEvent } from "react";
import { MlModelFamily } from "../../../analytics/mlModelContract";
import { datasetDeviceScope } from "../model/datasetDeviceScope";
import {
  selectedPipelineSteps,
  type PipelineContext,
  type PipelineEvidence,
} from "../model/pipelineContext";
import { applyPipelineEvidence } from "../model/pipelineEvidence";
import type { useMlPipelineSelection } from "./useMlPipelineSelection";
import type { useMlWorkspaceData } from "./useMlWorkspaceData";

/**
 * The selected pipeline with the loaded evidence for its steps. The first dataset and a matching
 * feature snapshot are selected when the page address does not name them.
 */
export function useMlPipeline(
  selection: ReturnType<typeof useMlPipelineSelection>,
  workspace: ReturnType<typeof useMlWorkspaceData>,
) {
  const { family, select, setFamily } = selection;
  const { datasetVersionId, snapshotId, horizonDays } = selection.context;
  const { datasets, datasetDetail, featureSnapshots, effective, devices } = workspace;
  const context: PipelineContext = {
    ...selection.context,
    accountId: effective?.accountId ?? null,
    deviceId: workspace.deviceMode ? (effective?.deviceId ?? null) : null,
    deviceType: workspace.deviceMode
      ? (devices.find((device) => device.id === effective?.deviceId)?.type ?? null)
      : null,
  };
  const labelsLoaded =
    workspace.labelsDatasetVersionId === datasetVersionId &&
    isOneOf(workspace.labelResource.status, [ResourceStatus.READY, ResourceStatus.EMPTY]);
  const evidence: PipelineEvidence = {
    datasets,
    snapshots: featureSnapshots,
    runs: workspace.trainingRuns,
    models: workspace.models,
    policies: workspace.policies,
    prediction: workspace.prediction,
    datasetDeviceIds:
      datasetDetail?.dataset?.datasetVersionId === datasetVersionId
        ? datasetDeviceScope(datasetDetail)
        : null,
    labels: labelsLoaded ? workspace.labels : null,
  };
  const steps = applyPipelineEvidence(selectedPipelineSteps(context, evidence), [
    ...workspace.sections,
    ...(family === MlModelFamily.FAILURE_PREDICTION
      ? [{ id: "labels", resource: workspace.labelResource }]
      : []),
  ]);
  const openDataset = useEffectEvent((selectedVersionId: string) => {
    void workspace.refreshLabels(selectedVersionId);
    if (selectedVersionId) void workspace.loadDatasetDetail(selectedVersionId);
    else workspace.setDatasetDetail(null);
  });
  useEffect(() => openDataset(datasetVersionId), [datasetVersionId]);
  const selectDefault = useEffectEvent((value: Partial<PipelineContext>) => select(value, true));
  useEffect(() => {
    if (!datasetVersionId && datasets[0])
      selectDefault({ datasetVersionId: datasets[0].datasetVersionId });
  }, [datasets, datasetVersionId]);
  useEffect(() => {
    if (snapshotId || !datasetVersionId) return;
    const snapshot = featureSnapshots.find(
      (item) =>
        item.datasetVersionId === datasetVersionId &&
        item.modelFamily === family &&
        (family !== MlModelFamily.FAILURE_PREDICTION || item.horizonDays === horizonDays),
    );
    if (snapshot) selectDefault({ snapshotId: snapshot.id });
  }, [featureSnapshots, datasetVersionId, snapshotId, horizonDays, family]);
  return { context, evidence, steps, select, setFamily };
}
