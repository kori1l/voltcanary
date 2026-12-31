import { useEffect, useRef } from "react";
import { MlDatasetStatus, type MlDatasetSummary } from "../../../analytics/mlDatasetContract";
import type { MlFeatureSnapshotResponse } from "../../../analytics/mlFeatureSnapshotsApi";
import { MlModelFamily } from "../../../analytics/mlModelContract";
import type { PipelineContext } from "../model/pipelineContext";
import { useTrainingDraft } from "./useTrainingDraft";

/**
 * The training draft together with the records it refers to. The draft follows the selected
 * pipeline, or the first ready records when the form is used without a pipeline.
 */
export function useTrainingSelection({
  accountId,
  datasets,
  featureSnapshots,
  pipeline,
}: {
  accountId: string;
  datasets: MlDatasetSummary[];
  featureSnapshots: MlFeatureSnapshotResponse[];
  pipeline?: PipelineContext;
}) {
  const editingFailureHorizon = useRef(false);
  const readyDatasets = datasets.filter((dataset) => dataset.status === MlDatasetStatus.READY);
  const [draft, setDraft, clearDraft, recovered] = useTrainingDraft(
    accountId,
    pipeline?.datasetVersionId || "new",
    pipeline,
  );
  const { datasetVersionId, featureSnapshotId, modelFamily } = draft;
  const selectedDataset = readyDatasets.find(
    (dataset) => dataset.datasetVersionId === datasetVersionId,
  );
  const availableSnapshots = featureSnapshots.filter(
    (snapshot) => snapshot.datasetVersionId === datasetVersionId,
  );
  const compatibleSnapshots = availableSnapshots.filter(
    (snapshot) => (snapshot.modelFamily ?? MlModelFamily.ANOMALY_DETECTION) === modelFamily,
  );
  const selectedSnapshot = availableSnapshots.find((snapshot) => snapshot.id === featureSnapshotId);

  const hasPipeline = pipeline !== undefined;
  useEffect(() => {
    if (!hasPipeline && !datasetVersionId && readyDatasets[0]) {
      setDraft((current) => ({ ...current, datasetVersionId: readyDatasets[0].datasetVersionId }));
    }
  }, [hasPipeline, datasetVersionId, readyDatasets, setDraft]);
  const {
    datasetVersionId: pipelineDatasetId,
    snapshotId: pipelineSnapshotId,
    family: pipelineFamily,
    horizonDays: pipelineHorizonDays,
  } = pipeline ?? {};
  // setDraft changes with the draft scope, so a draft restored for another account
  // is aligned with the selected pipeline again.
  useEffect(() => {
    if (
      pipelineDatasetId === undefined ||
      pipelineSnapshotId === undefined ||
      pipelineFamily === undefined
    )
      return;
    setDraft((previous) => ({
      ...previous,
      datasetVersionId: pipelineDatasetId,
      featureSnapshotId: pipelineSnapshotId,
      modelFamily: pipelineFamily,
      failureHorizonDays: editingFailureHorizon.current
        ? previous.failureHorizonDays
        : (pipelineHorizonDays ?? previous.failureHorizonDays),
    }));
  }, [pipelineDatasetId, pipelineSnapshotId, pipelineFamily, pipelineHorizonDays, setDraft]);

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
    if (!hasPipeline && datasetVersionId && !featureSnapshotId && compatibleSnapshots[0]) {
      setDraft((current) => ({
        ...current,
        featureSnapshotId: compatibleSnapshots[0].id,
        failureHorizonDays:
          modelFamily === MlModelFamily.FAILURE_PREDICTION
            ? (compatibleSnapshots[0].horizonDays ?? current.failureHorizonDays)
            : current.failureHorizonDays,
      }));
    }
  }, [
    hasPipeline,
    compatibleSnapshots,
    datasetVersionId,
    featureSnapshotId,
    modelFamily,
    setDraft,
  ]);

  return {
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
  };
}
