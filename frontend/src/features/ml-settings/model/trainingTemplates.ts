import { MlModelFamily } from "../../../analytics/mlModelContract";
import { t } from "../../../i18n";
import type { WorkflowMode } from "./mlConsolePresentation";

/** Longest prediction horizon that the analytics service accepts. */
export const MAX_HORIZON_DAYS = 365;

/** Template that the analytics service uses when a snapshot names none. */
export const DEFAULT_FEATURE_TEMPLATE_ID = "generic-appliance";
export const DEFAULT_FEATURE_TEMPLATE_VERSION = "template-v1";

export type TrainingTemplate = {
  modelFamily: WorkflowMode;
  title: string;
  badge: string;
  description: string;
  defaultAlgorithm: string;
  algorithms: string[];
  checklist: string[];
};

export const trainingTemplates: Record<TrainingTemplate["modelFamily"], TrainingTemplate> = {
  ANOMALY_DETECTION: {
    modelFamily: MlModelFamily.ANOMALY_DETECTION,
    get title() {
      return t("features.anomalyDetection");
    },
    get badge() {
      return t("features.operationalBaseline");
    },
    get description() {
      return t("features.findUnusualTelemetryPatternsAndKeepBaselineFallbackAvailable");
    },
    defaultAlgorithm: "baseline-statistical-anomaly-v1",
    algorithms: ["baseline-statistical-anomaly-v1"],
    get checklist() {
      return [
        t("features.useAReadyDatasetWithNormalizedTelemetry2"),
        t("features.generateAnAnomalyFeatureSnapshotForTheSelectedDataset"),
        t("features.approveOnlyAfterArtifactLoadAndModelOnlySmoke2"),
      ];
    },
  },
  FAILURE_PREDICTION: {
    modelFamily: MlModelFamily.FAILURE_PREDICTION,
    get title() {
      return t("design.failurePrediction");
    },
    get badge() {
      return t("features.outcomeSupervised");
    },
    get description() {
      return t("features.estimateFailureOrCorrectiveMaintenanceRiskForAFixedFuture");
    },
    defaultAlgorithm: "sklearn-logistic-regression-failure-v1",
    algorithms: ["sklearn-logistic-regression-failure-v1", "sklearn-random-forest-failure-v1"],
    get checklist() {
      return [
        t("features.generateHorizonLabelsForTheSameDatasetAndHorizon"),
        t("features.confirmEnoughPositiveOutcomesAndLabelCoverageBeforeTraining2"),
        t("features.reviewTheModelCardAndApprovalGatesBeforePromotion2"),
      ];
    },
  },
};

export function humanizeAlgorithm(value: string) {
  return value
    .replace(/-v\d+$/i, "")
    .split("-")
    .map((part) =>
      part === "sklearn" ? "sklearn" : part.replace(/^./, (match) => match.toUpperCase()),
    )
    .join(" ");
}

export function defaultFeatureFamilies(modelFamily: WorkflowMode) {
  if (modelFamily === MlModelFamily.FAILURE_PREDICTION) {
    return [
      "rolling_stats",
      "baseline_deviation",
      "missing_data",
      "time",
      "device_context",
      "label",
    ];
  }
  return ["rolling_stats", "baseline_deviation", "missing_data", "time", "label"];
}
