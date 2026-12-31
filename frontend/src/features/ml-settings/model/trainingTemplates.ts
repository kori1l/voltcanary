import { MlModelFamily } from "../../../analytics/mlModelContract";
import { t } from "../../../i18n";
import type { WorkflowMode } from "./mlConsolePresentation";

/** Longest prediction horizon that the analytics service accepts. */
export const MAX_HORIZON_DAYS = 365;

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
    checklist: [
      "Use a READY dataset with normalized telemetry.",
      "Generate an anomaly feature snapshot for the selected dataset.",
      "Approve only after artifact load and model-only smoke inference pass.",
    ],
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
    checklist: [
      "Generate horizon labels for the same dataset and horizon.",
      "Confirm enough positive outcomes and label coverage before training.",
      "Review the model card and approval gates before promotion.",
    ],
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
