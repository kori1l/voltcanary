import { FailureRiskBand, RiskDriverDirection } from "../../../analytics/predictionContract";
import { PredictionModelType } from "../../../analytics/predictionContract";
import { t, type MessageKey } from "../../../i18n";
import {
  PredictionFallbackReason,
  PredictionPath,
  PredictionStatus,
} from "../../../analytics/predictionContract";

const fallbackMessageKeys = {
  [PredictionFallbackReason.NONE]: "features.predictionFallbackNONE",
  [PredictionFallbackReason.BASELINE_HEURISTIC_FALLBACK]:
    "features.predictionFallbackBASELINE_HEURISTIC_FALLBACK",
  [PredictionFallbackReason.POLICY_DISABLED]: "features.predictionFallbackPOLICY_DISABLED",
  [PredictionFallbackReason.ACCOUNT_UNKNOWN]: "features.predictionFallbackACCOUNT_UNKNOWN",
  [PredictionFallbackReason.ML_DISABLED]: "features.predictionFallbackML_DISABLED",
  [PredictionFallbackReason.CANARY_NOT_INCLUDED]: "features.predictionFallbackCANARY_NOT_INCLUDED",
  [PredictionFallbackReason.INCOMPATIBLE_DEVICE_TYPE]:
    "features.predictionFallbackINCOMPATIBLE_DEVICE_TYPE",
  [PredictionFallbackReason.INCOMPATIBLE_FEATURE_SCHEMA]:
    "features.predictionFallbackINCOMPATIBLE_FEATURE_SCHEMA",
  [PredictionFallbackReason.MAINTENANCE_SUPPRESSED]:
    "features.predictionFallbackMAINTENANCE_SUPPRESSED",
  [PredictionFallbackReason.ML_UNAVAILABLE_OR_BASELINE_FALLBACK]:
    "features.predictionFallbackML_UNAVAILABLE_OR_BASELINE_FALLBACK",
} satisfies Record<PredictionFallbackReason, MessageKey>;
const pathMessageKeys = {
  [PredictionPath.SHADOW]: "features.predictionPathSHADOW",
  [PredictionPath.ACTIVE]: "features.predictionPathACTIVE",
  [PredictionPath.CANARY]: "features.predictionPathCANARY",
  [PredictionPath.DISABLED]: "features.predictionPathDISABLED",
  [PredictionPath.FALLBACK]: "features.predictionPathFALLBACK",
} satisfies Record<PredictionPath, MessageKey>;

export function predictionFallbackLabel(reason: PredictionFallbackReason | null | undefined) {
  return t(fallbackMessageKeys[reason ?? PredictionFallbackReason.NONE]);
}
export function predictionPathLabel(path: PredictionPath | null | undefined) {
  return path == null ? t("aiAgent.unknown") : t(pathMessageKeys[path]);
}

const statusMessageKeys = {
  [PredictionStatus.BASELINE_HEURISTIC]: "features.predictionStatusBASELINE_HEURISTIC",
  [PredictionStatus.TRAINED_MODEL]: "features.predictionStatusTRAINED_MODEL",
  [PredictionStatus.FEATURE_SCHEMA_MISMATCH]: "features.predictionStatusFEATURE_SCHEMA_MISMATCH",
  [PredictionStatus.FEATURES_UNAVAILABLE]: "features.predictionStatusFEATURES_UNAVAILABLE",
  [PredictionStatus.INSUFFICIENT_DATA]: "features.predictionStatusINSUFFICIENT_DATA",
  [PredictionStatus.MODEL_UNAVAILABLE]: "features.predictionStatusMODEL_UNAVAILABLE",
  [PredictionStatus.MODEL_INCOMPATIBLE]: "features.predictionStatusMODEL_INCOMPATIBLE",
  [PredictionStatus.INSUFFICIENT_LABELS]: "features.predictionStatusINSUFFICIENT_LABELS",
  [PredictionStatus.DISABLED]: "features.predictionStatusDISABLED",
  [PredictionStatus.CANARY_NOT_INCLUDED]: "features.predictionStatusCANARY_NOT_INCLUDED",
  [PredictionStatus.INCOMPATIBLE_MODEL]: "features.predictionStatusINCOMPATIBLE_MODEL",
  [PredictionStatus.SUPPRESSED_MAINTENANCE]: "features.predictionStatusSUPPRESSED_MAINTENANCE",
  [PredictionStatus.UNAVAILABLE]: "features.predictionStatusUNAVAILABLE",
  [PredictionStatus.AVAILABLE]: "features.predictionStatusAVAILABLE",
  [PredictionStatus.SHADOW]: "features.predictionStatusSHADOW",
} satisfies Record<PredictionStatus, MessageKey>;
export function predictionStatusLabel(status: PredictionStatus) {
  return t(statusMessageKeys[status]);
}

const modelTypeMessageKeys = {
  [PredictionModelType.NONE]: "aiAgent.unavailable",
  [PredictionModelType.BASELINE_HEURISTIC]: "features.runtimeTypeBaseline",
  [PredictionModelType.TRAINED_TABULAR_ANOMALY]: "features.runtimeTypeAnomaly",
  [PredictionModelType.TRAINED_FAILURE_PREDICTION]: "features.runtimeTypeFailure",
} satisfies Record<PredictionModelType, MessageKey>;
export function predictionModelTypeLabel(type: PredictionModelType | undefined) {
  return t(modelTypeMessageKeys[type ?? PredictionModelType.NONE]);
}

const failureBandMessageKeys = {
  [FailureRiskBand.LOW]: "features.failureBandLow",
  [FailureRiskBand.MEDIUM]: "features.failureBandMedium",
  [FailureRiskBand.HIGH]: "features.failureBandHigh",
  [FailureRiskBand.CRITICAL]: "features.failureBandCritical",
} satisfies Record<FailureRiskBand, MessageKey>;
const directionMessageKeys = {
  [RiskDriverDirection.INCREASES_RISK]: "features.raisesRisk",
  [RiskDriverDirection.DECREASES_RISK]: "features.lowersRisk",
  [RiskDriverDirection.MODEL_IMPORTANCE]: "features.globalFeatureImportance",
} satisfies Record<RiskDriverDirection, MessageKey>;
export function failureRiskBandLabel(band: FailureRiskBand | null | undefined) {
  return band == null ? t("features.unbanded") : t(failureBandMessageKeys[band]);
}
export function riskDriverDirectionLabel(direction: RiskDriverDirection) {
  return t(directionMessageKeys[direction]);
}
