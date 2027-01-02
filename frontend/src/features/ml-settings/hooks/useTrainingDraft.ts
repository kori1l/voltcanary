import { codeLabel } from "../../../shared/codeLabel";
import type { DatasetWorkbenchModelFamily } from "../../ml-datasets/model/datasetWorkbench.types";
import { isOneOf } from "../../../shared/valueMembership";
import { MlModelFamily } from "../../../analytics/mlModelContract";
import type { MlFeatureSnapshotResponse } from "../../../analytics/mlFeatureSnapshotsApi";
import { useTranslation } from "react-i18next";
import { t } from "../../../i18n";
import { decodeDraftFields, draftScope } from "../../../components/scopedDrafts";
import { useScopedDraftValue } from "../../../components/useScopedDraftValue";

export type TrainingDraft = {
  datasetVersionId: string;
  featureSnapshotId: string;
  modelFamily: DatasetWorkbenchModelFamily;
  algorithm: string;
  failureHorizonDays: number;
  minimumPositiveLabels: number;
  minimumLabelCoverage: number;
};

export function useTrainingDraft(
  accountId: string,
  datasetVersionId = "new",
  selection?: {
    snapshotId: string;
    family: TrainingDraft["modelFamily"];
    horizonDays: number | null;
  },
) {
  useTranslation();
  const initial: TrainingDraft = {
    datasetVersionId: datasetVersionId === "new" ? "" : datasetVersionId,
    featureSnapshotId: selection?.snapshotId ?? "",
    modelFamily: selection?.family ?? MlModelFamily.ANOMALY_DETECTION,
    algorithm: "baseline-statistical-anomaly-v1",
    failureHorizonDays: selection?.horizonDays ?? 14,
    minimumPositiveLabels: 20,
    minimumLabelCoverage: 0.8,
  };
  const scope = draftScope(accountId, `training.${datasetVersionId || "new"}`, "new-run-v1");
  return useScopedDraftValue(
    scope,
    initial,
    (data) => {
      const decoded = decodeDraftFields(data, initial);
      if (
        decoded?.modelFamily &&
        !isOneOf(decoded.modelFamily, [
          MlModelFamily.ANOMALY_DETECTION,
          MlModelFamily.FAILURE_PREDICTION,
        ])
      )
        return null;
      if (
        datasetVersionId !== "new" &&
        decoded?.datasetVersionId &&
        decoded.datasetVersionId !== datasetVersionId
      )
        return null;
      return decoded;
    },
    `voltcanary.ml.${accountId}.training.ANOMALY_DETECTION.training-run`,
  );
}

export function trainingBlockReason(
  datasetVersionId: string,
  featureSnapshotId: string,
  selectedSnapshot: MlFeatureSnapshotResponse | undefined,
  modelFamily: DatasetWorkbenchModelFamily,
  failureHorizonDays: number,
) {
  if (!datasetVersionId) {
    return t("features.selectAReadyDatasetBeforeQueueingTraining");
  }
  if (!featureSnapshotId) {
    return t("features.selectOrGenerateAFeatureSnapshotBeforeQueueingTraining");
  }
  if (!selectedSnapshot) {
    return t("features.selectedFeatureSnapshotIsUnavailableGenerateOrSelectA");
  }
  if (selectedSnapshot.modelFamily && selectedSnapshot.modelFamily !== modelFamily) {
    return t("features.featureSnapshotFamilyValueMustMatchTrainingFamilyValue", {
      value0: codeLabel(selectedSnapshot.modelFamily),
      value1: codeLabel(modelFamily),
    });
  }
  if (
    modelFamily === MlModelFamily.FAILURE_PREDICTION &&
    (!failureHorizonDays || failureHorizonDays < 1)
  ) {
    return t("features.failurePredictionRequiresAPositiveHorizon");
  }
  if (
    modelFamily === MlModelFamily.FAILURE_PREDICTION &&
    selectedSnapshot.horizonDays &&
    selectedSnapshot.horizonDays !== failureHorizonDays
  ) {
    return t("features.featureSnapshotHorizonValueMustMatchTrainingHorizonValue", {
      value0: selectedSnapshot.horizonDays,
      value1: failureHorizonDays,
    });
  }
  return null;
}
